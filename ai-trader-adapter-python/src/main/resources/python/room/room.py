"""The program's own part inside the interpreter: runs one script and collects what it shows.

A script runs in a fresh namespace every time, so what a result shows depends on its code and on the data of
the moment and on nothing that ran before. What it prints, the tables and the charts are kept in the order in
which they appeared.
"""
import ast
import base64
import builtins
import datetime
import decimal
import gc
import io
import json
import linecache
import math
import numbers
import random
import re
import sys
import textwrap
import time
import traceback
import types
import warnings

import numpy as np
import pandas as pd

import desk

SCRIPT = "<Auswertung>"
MOST_TEXT = 40_000
MOST_ROWS = 1_000
MOST_COLUMNS = 60
MOST_CELL = 400
MOST_PICTURES = 12
MOST_PARTS = 60
MOST_PLACES = 6
# Rows of a summary that count something: whole numbers, whatever pandas made of them.
COUNTED = re.compile(r"(?i)^(count|size|n|nobs)$|anzahl|zahl der|fälle|tage$|trades|abschlüsse|beobachtungen|meldungen")
MONTHS = {"Mar": "Mär", "May": "Mai", "Oct": "Okt", "Dec": "Dez", "January": "Januar", "February": "Februar",
          "March": "März", "June": "Juni", "July": "Juli", "October": "Oktober", "December": "Dezember"}

# A number as Python prints it, 12.3 or 1,234.5, but no time and no version.
DECIMAL = re.compile(r"(?<![\w.,:])([+\-−]?)(\d{1,3}(?:,\d{3})+|\d+)\.(\d+)(?![\w:]|\.\d| Uhr)(\.?)")
# A whole number with the thousands apart, 2,674: left alone, it would read as two and a bit in German.
THOUSANDS = re.compile(r"(?<![\w.,:])[1-9]\d{0,2}(?:,\d{3})+(?![\w:]|[.,]\d)")
# A dict or a list of numbers, printed as Python writes it.
CODE = re.compile(r"['\"]: |\d\.\d+, ?[+\-]?\d")

# The page the running script writes on.
_page = None

# How numpy, decimal, desk and the interpreter are before any script has touched them.
_ERRORS, _DECIMAL, _DEPTH = np.geterr(), decimal.getcontext().copy(), sys.getrecursionlimit()
_DESK = {name: getattr(desk, name) for name in desk.__all__}


class _Page:
    def __init__(self, look):
        self.look = look
        self.parts = []
        self.notes = []
        self.characters = 0
        self.pictures = 0
        self.cut = False

    def text(self, text):
        if not text:
            return
        room = MOST_TEXT - self.characters
        if room <= 0:
            self.cut = True
            return
        if len(text) > room:
            text, self.cut = text[:room], True
        self.characters += len(text)
        if self.parts and self.parts[-1]["kind"] == "text":
            self.parts[-1]["text"] += text
        elif len(self.parts) < MOST_PARTS:
            self.parts.append({"kind": "text", "text": text})

    def add(self, part):
        if len(self.parts) < MOST_PARTS:
            self.parts.append(part)
        else:
            self.cut = True

    def note(self, text):
        if text not in self.notes and len(self.notes) < 20:
            self.notes.append(text[:600])


class _Out(io.TextIOBase):
    """What the script prints. Errors a library writes go beside it as a note."""

    def __init__(self, note):
        self._note = note

    def writable(self):
        return True

    def write(self, text):
        if _page is not None:
            if self._note:
                if text.strip():
                    _page.note(text.strip())
            else:
                _page.text(text)
        return len(text)


def _german(text):
    """Printed numbers the way the user reads them everywhere else in the program: 12,3 instead of 12.3, 2.674 instead of 2,674."""
    def comma(found):
        sign, whole, part, dot = found.groups()
        day = dot and len(part) == 2 and 1 <= int(part) <= 12 and whole.isdigit() and 1 <= int(whole) <= 31
        thousands = len(part) == 3 and whole.isdigit() and len(whole) <= 3 and whole != "0"  # 12.345 is German already
        return found[0] if day or thousands else sign + whole.replace(",", ".") + "," + part + dot
    return "".join(line if CODE.search(line) else DECIMAL.sub(comma, THOUSANDS.sub(lambda found: found[0].replace(",", "."), line))
                   for line in text.splitlines(keepends=True))


# --- tables --------------------------------------------------------------------------------------------------

def _plain(value):
    """One cell as JSON knows it. Numbers that are none, and missing values, are empty."""
    if value is None or value is pd.NaT or value is pd.NA:
        return None
    if isinstance(value, (bool, np.bool_)):
        return bool(value)
    if isinstance(value, numbers.Integral):
        return int(value)
    if isinstance(value, (numbers.Real, decimal.Decimal)):
        value = float(value)
        return value if math.isfinite(value) else None
    if isinstance(value, (pd.Timestamp, datetime.datetime)):
        midnight = value.hour == value.minute == value.second == 0
        return value.strftime("%d.%m.%Y" if midnight else "%d.%m.%Y %H:%M")
    if isinstance(value, datetime.date):
        return value.strftime("%d.%m.%Y")
    if isinstance(value, (pd.Timedelta, datetime.timedelta)):
        days = value.total_seconds() / 86400
        return f"{days:g} Tage".replace(".", ",")
    if isinstance(value, pd.Interval):
        return f"{_short(value.left)} bis {_short(value.right)}"
    if isinstance(value, pd.Period):
        return str(value)
    if isinstance(value, complex):
        return str(value)
    text = str(value)
    return text if len(text) <= MOST_CELL else text[:MOST_CELL] + "…"


def _short(number):
    try:
        return (f"{number:.0f}" if 10_000 <= abs(number) < 1e15 else f"{number:.5g}").replace(".", ",")
    except (TypeError, ValueError):
        return str(number)


def _name(label):
    if isinstance(label, tuple):
        return " · ".join(str(_plain(part)) for part in label if str(part) != "")
    plain = _plain(label)
    return "" if plain is None else str(plain)


def _kind(series):
    kind = series.dtype
    if pd.api.types.is_bool_dtype(kind):
        return "flag"
    if pd.api.types.is_numeric_dtype(kind) and not pd.api.types.is_complex_dtype(kind):
        return "number"
    if pd.api.types.is_datetime64_any_dtype(kind):
        return "time"
    values = [v for v in series.head(200) if not _missing(v)]
    if values and all(isinstance(v, (numbers.Real, decimal.Decimal)) and not isinstance(v, bool) for v in values):
        return "number"
    return "text"


def _missing(value):
    """Whether a cell holds nothing. Never by comparing whatever is in it: pd.NA and an array have no answer to that."""
    return value is None or value is pd.NaT or value is pd.NA or isinstance(value, (numbers.Real, decimal.Decimal)) and value != value


def _digits(values, name=""):
    """How many decimals a column needs: as few as keep neighbouring values apart, at most four for small ones."""
    known = [v for v in values if isinstance(v, float) and v == v and v != 0]
    if not known or all(v == int(v) for v in known if abs(v) < 1e15):
        return 0
    middle = sorted(map(abs, known))[len(known) // 2]
    if middle >= 1000:
        return 0 if middle >= 100_000 else 1
    if middle >= 2 or middle >= 0.1 and "%" in name:
        return 2
    if middle >= 0.1:
        # An exchange rate such as 0,8512 or 1,0662 moves in its last decimals, a correlation or a ratio does not.
        return 2 if max(known) - min(known) >= 0.2 * middle or all(v == round(v, 2) for v in known) else 4
    if middle >= 0.01:
        return 4
    return 6


def _worded(value):
    """A number between words, in a column that holds both."""
    if not isinstance(value, float):
        return str(value) if isinstance(value, int) and not isinstance(value, bool) else value
    return f"{value:,.{_digits([value])}f}".translate(str.maketrans(",.", ".,"))


def _numbers_only(index, kinds):
    """Whether an index says nothing: the row numbers of a table, also what sorting and filtering left of them."""
    if index.nlevels > 1 or index.name is not None:
        return False
    return isinstance(index, pd.RangeIndex) or pd.api.types.is_integer_dtype(index.dtype) and "text" in kinds


def _table(value, title):
    frame = value.to_frame() if isinstance(value, pd.Series) else value
    if isinstance(value, pd.Series) and value.name is None:
        frame.columns = ["Wert"]
    rows, columns = frame.shape
    shown = frame.iloc[:MOST_ROWS, :MOST_COLUMNS]
    names, kinds, content = [], [], []
    for position in range(shown.shape[1]):
        column = shown.iloc[:, position]
        names.append(_name(shown.columns[position]))
        kinds.append(_kind(column))
        content.append([_plain(v) for v in column])
    plain_index = _numbers_only(shown.index, kinds)
    for level in reversed(range(0 if plain_index else shown.index.nlevels)):
        values = shown.index.get_level_values(level)
        names.insert(0, _name(shown.index.names[level]) if shown.index.names[level] is not None else "")
        kinds.insert(0, _kind(pd.Series(values)))
        content.insert(0, [_plain(v) for v in values])
    counted = [] if plain_index else [row for row, label in enumerate(content[0]) if COUNTED.search(str(label))]
    for kind, column in zip(kinds, content):
        if kind == "text":
            column[:] = map(_worded, column)
        for row in counted:
            if isinstance(column[row], float) and column[row].is_integer():
                column[row] = int(column[row])
    heads = [{"name": n, "kind": k, "digits": _digits(c, n) if k == "number" else 0}
             for n, k, c in zip(names, kinds, content)]
    return {"kind": "table", "title": title or "", "columns": heads,
            "rows": [list(row) for row in zip(*content)] if content else [],
            "index": 0 if plain_index else shown.index.nlevels,
            "moreRows": max(0, rows - MOST_ROWS), "moreColumns": max(0, columns - MOST_COLUMNS)}


# --- charts --------------------------------------------------------------------------------------------------

def _style(look):
    """The colours of the program and quiet axes, set before every run because a script may change them."""
    import matplotlib
    import matplotlib.style
    from cycler import cycler
    matplotlib.rcdefaults()
    matplotlib.use("agg", force=True)
    ink, muted, grid, surface = look["ink"], look["muted"], look["grid"], look["surface"]
    blue, orange = look["series"][0], look["series"][1]
    _scale("desk", [_mix(surface, blue, 0.12), blue, _mix(blue, ink, 0.6)])
    _scale("desk_diverging", [blue, _mix(surface, muted, 0.3), orange])
    width = look["width"] / 100
    matplotlib.rcParams.update({
        "figure.figsize": (width, min(max(width * 0.54, 3.4), 5.0)), "figure.dpi": 100, "figure.constrained_layout.use": True,
        "figure.max_open_warning": 0,
        "figure.facecolor": surface, "axes.facecolor": surface, "savefig.facecolor": surface,
        "axes.edgecolor": grid, "axes.linewidth": 0.8, "axes.labelcolor": muted, "axes.titlecolor": ink,
        "axes.titlelocation": "left", "axes.titlesize": 12, "axes.titleweight": "bold", "axes.titlepad": 10,
        "axes.spines.top": False, "axes.spines.right": False, "axes.axisbelow": True,
        "axes.grid": True, "grid.color": grid, "grid.linewidth": 0.7, "grid.linestyle": "-",
        "axes.prop_cycle": cycler(color=look["series"]), "axes.formatter.use_locale": True,
        "axes.formatter.useoffset": False, "axes.formatter.limits": (-5, 9),
        "text.color": ink, "xtick.color": grid, "ytick.color": grid, "xtick.labelcolor": muted,
        "ytick.labelcolor": muted, "xtick.labelsize": 9, "ytick.labelsize": 9, "axes.labelsize": 9.5,
        "font.size": 10, "legend.frameon": False, "legend.fontsize": 9, "legend.labelcolor": ink,
        "figure.titlesize": 13, "figure.titleweight": "bold",
        "lines.linewidth": 1.5, "lines.solid_capstyle": "round", "lines.solid_joinstyle": "round",
        "lines.markersize": 5.5, "patch.linewidth": 0.0, "patch.edgecolor": surface,
        "hist.bins": 40, "boxplot.flierprops.markeredgecolor": muted, "boxplot.boxprops.color": muted,
        "boxplot.whiskerprops.color": muted, "boxplot.capprops.color": muted, "image.cmap": "desk",
    })
    import matplotlib.pyplot as plt
    plt.close("all")
    plt.show = _show_open
    matplotlib.figure.Figure.show = lambda figure, *_, **__: _picture(figure)
    # Charts lay themselves out, also after they were fitted to the page; what this call fixes before that cuts labels off.
    matplotlib.figure.Figure.tight_layout = lambda *_, **__: None
    # A ready-made style would bring its own colours along.
    matplotlib.style.use = lambda *_, **__: None
    pd.reset_option("^plotting")
    # pandas counts days by their frequency on its axes; a forecast drawn into such a chart by its dates is out of sight.
    pd.plotting.plot_params["x_compat"] = True
    return plt


def _mix(first, second, share):
    """The colour that lies the given share of the way from the first to the second."""
    a, b = (tuple(int(c[i:i + 2], 16) for i in (1, 3, 5)) for c in (first, second))
    return "#" + "".join(f"{round(x + (y - x) * share):02x}" for x, y in zip(a, b))


def _scale(name, colours):
    """One hue for more and less, two around a grey middle for up and down: the scales of the heat maps."""
    import matplotlib
    from matplotlib.colors import LinearSegmentedColormap
    if name in matplotlib.colormaps:
        matplotlib.colormaps.unregister(name)
    matplotlib.colormaps.register(LinearSegmentedColormap.from_list(name, colours))


def _german_numbers():
    """The interpreter knows no German locale; the few places that ask for one get its signs from here."""
    import locale
    locale._override_localeconv = {"decimal_point": ",", "thousands_sep": ".", "grouping": [3, 3, 0]}


def _dates(axis):
    """An axis of dates says no more than it must, unless the script wants it otherwise. Dates know no locale either, so
    the axis gets the German months when it writes its labels."""
    from matplotlib.dates import AutoDateFormatter, ConciseDateFormatter
    if isinstance(axis.get_major_formatter(), (AutoDateFormatter, ConciseDateFormatter)):
        axis.set_major_formatter(ConciseDateFormatter(
            axis.get_major_locator(), formats=["%Y", "%b", "%d.%m.", "%H:%M", "%H:%M", "%H:%M:%S"],
            zero_formats=["", "%b\n%Y", "%d.%m.", "%d.%m.", "%H:%M", "%H:%M"],
            offset_formats=["", "%Y", "%Y", "%d.%m.%Y", "%d.%m.%Y", "%d.%m.%Y"]))
        axis.get_offset_text().set(color=_page.look["muted"], fontsize=9)
        # pandas turns the dates of a series with gaps.
        axis.set_tick_params(rotation=0)
        for label in axis.get_ticklabels():
            label.set_horizontalalignment("center")
    for formatter in (axis.get_major_formatter(), axis.get_minor_formatter()):
        if "Date" in type(formatter).__name__:
            write = formatter.format_ticks
            formatter.format_ticks = lambda values, write=write: [
                re.sub(r"[A-Z][a-z]{2,}", lambda word: MONTHS.get(word[0], word[0]), text) for text in write(values)]


def _show_open(*_, **__):
    """plt.show(): every open chart goes onto the page and is closed."""
    if "matplotlib.pyplot" not in sys.modules:
        return
    plt = sys.modules["matplotlib.pyplot"]
    for number in plt.get_fignums():
        _picture(plt.figure(number))


def _picture(figure):
    page = _page
    if page is None:
        return
    plt = sys.modules["matplotlib.pyplot"]
    if not figure.axes and not figure.texts:
        plt.close(figure)
        return
    if page.pictures >= MOST_PICTURES:
        page.cut = True
        plt.close(figure)
        return
    page.pictures += 1
    for axes in figure.axes:
        _quiet(axes)
    title = figure.get_suptitle() or next((_title(a) for a in figure.axes if _title(a)), "")
    about = _about(figure)
    width, height = figure.get_size_inches()
    # A chart wider than its page is scaled down there, its letters too: so it is drawn as wide as the page, and only
    # what needs the room, a heat map or several charts side by side, a little wider.
    across, down = _grid([axes for axes in figure.axes if axes.get_label() != "<colorbar>"])
    crowded = across > 1 or any(axes.images for axes in figure.axes)
    fits = min(max(width, 3), max(page.look["width"] / 100 * (1.25 if crowded else 1), 3 * across))
    height = min(max(height * fits / width, min(height, max(3.4, 2.6 * down)), 2), 24)
    figure.set_size_inches(fits, height)
    try:
        _fit(figure)
    except Exception as failure:  # a chart that could look better is better than none
        page.note(f"Beschriftung: {failure}")
    store = io.BytesIO()
    figure.savefig(store, format="png", dpi=200, facecolor=figure.get_facecolor())
    page.add({"kind": "picture", "title": " ".join(title.split()), "about": about,
              "png": base64.b64encode(store.getvalue()).decode("ascii")})
    plt.close(figure)


def _grid(charts):
    """How many charts of a figure stand side by side, and how many below each other."""
    boxes = [axes.get_position() for axes in charts]

    def most(low, high, other_low, other_high):
        counts = [1]
        for box in boxes:
            apart = {round(getattr(one, low), 2) for one in boxes
                     if (getattr(one, low) > getattr(box, high) - 0.01 or getattr(one, high) < getattr(box, low) + 0.01)
                     and min(getattr(one, other_high), getattr(box, other_high)) - max(getattr(one, other_low), getattr(box, other_low)) > 0.01}
            counts.append(1 + len(apart))
        return max(counts)
    return most("x0", "x1", "y0", "y1"), most("y0", "y1", "x0", "x1")


def _fit(figure):
    """What is longer than the place it has goes on in the next line or is turned, instead of being cut off."""
    figure.draw_without_rendering()
    width, height = figure.bbox.width - 8, figure.bbox.height - 8
    if figure._suptitle is not None:
        _wrap(figure._suptitle, width)
    charts = [axes for axes in figure.axes if axes.name == "rectilinear" and axes.get_label() != "<colorbar>"]
    for axes in charts:
        here = axes.bbox
        # A colour bar is a neighbour only where it is higher than its heat map.
        right = min([other.bbox.x0 - 12 for other in figure.axes if other.bbox.x0 > here.x1 and other.bbox.y0 < here.y1
                     and other.bbox.y1 > here.y0 + (here.height + 4 if other not in charts else 0)], default=width)
        lone = right == width and here.x0 < figure.bbox.width / 2
        _wrap(axes._left_title, right - here.x0)
        _wrap(axes.title, here.width)
        _wrap(axes.xaxis.label, width if lone else here.width)
        stacked = any(other is not axes and other.bbox.x0 < here.x1 and other.bbox.x1 > here.x0 for other in charts)
        _wrap(axes.yaxis.label, here.height + 8 if stacked else height)
        _fit_marks(axes)
        if axes.images and axes.texts:
            # Figures in the cells of a heat map: smaller where they run into each other, none where nobody could read them.
            cells = np.ma.asarray(axes.images[0].get_array()).shape[1]
            share = here.width / cells * 0.94 / max(text.get_window_extent().width for text in axes.texts)
            for text in list(axes.texts) if share < 1 else ():
                size = text.get_fontsize() * share
                text.set_fontsize(size) if size >= 5 else text.remove()


def _fit_marks(axes):
    """The marks below a chart must not run into each other: fewer dates, or names that are turned."""
    from matplotlib.dates import AutoDateLocator, ConciseDateFormatter
    labels = [label for label in axes.get_xticklabels() if label.get_visible() and label.get_text()]
    places = [label.get_window_extent() for label in labels if label.get_rotation() == 0]
    if not any(one.x1 + 3 > other.x0 for one, other in zip(places, places[1:]) if one.x0 < other.x0):
        return
    if isinstance(axes.xaxis.get_major_formatter(), ConciseDateFormatter):
        most = max(2, int(axes.bbox.width / (max(place.width for place in places) + 14)))
        axes.xaxis.set_major_locator(AutoDateLocator(minticks=2, maxticks=most))
        _dates(axes.xaxis)
        return
    axes.tick_params(axis="x", labelrotation=90 if len(labels) > 25 else 45)
    for label in labels:
        label.set(horizontalalignment="right", rotation_mode="anchor")


def _wrap(text, room):
    words = text.get_text()
    size = text.get_window_extent().height if text.get_rotation() == 90 else text.get_window_extent().width
    if not words.strip() or size <= room:
        return
    lines = words.split("\n")
    letters = max(12, int(max(map(len, lines)) * room / size * 0.96))
    text.set_text("\n".join(textwrap.fill(line, letters) for line in lines))


def _bars(axes):
    """The bars of an axes and whether they lie: then their widths carry the values, not their heights."""
    from matplotlib.container import BarContainer
    groups = [group for group in axes.containers if isinstance(group, BarContainer)]
    return [bar for group in groups for bar in group.patches], bool(groups) and groups[0].orientation == "horizontal"


def _quiet(axes):
    """Grid lines only where they help reading: none across a heat map, along the values for lines and bars."""
    if axes.get_xlabel() in ("time", "day", "period"):
        # Named by pandas after the index of the program's tables; dates speak for themselves.
        axes.set_xlabel("")
    _dates(axes.xaxis)
    if axes.name != "rectilinear":
        return
    from matplotlib.collections import QuadMesh
    if axes.images or any(isinstance(field, QuadMesh) for field in axes.collections):
        axes.grid(False)
        for spine in axes.spines.values():
            spine.set_visible(False)
        axes.tick_params(length=0)
        return
    bars, lying = _bars(axes)
    if lying:
        axes.grid(False, axis="y")
    elif bars or axes.lines:
        axes.grid(False, axis="x")


def _title(axes):
    return axes.get_title(loc="left") or axes.get_title(loc="center") or axes.get_title(loc="right")


def _about(figure):
    """What a chart shows in words and numbers, for a reader who does not see the picture."""
    lines = []
    for axes in figure.axes:
        if axes.get_label() == "<colorbar>":
            continue
        lines.append(" · ".join(part for part in (_title(axes), axes.get_xlabel() and "x: " + axes.get_xlabel(),
                                                  axes.get_ylabel() and "y: " + axes.get_ylabel()) if part)
                     or "Diagramm ohne Titel")
        for line in axes.lines[:12]:
            y = np.asarray(line.get_ydata(), dtype="float64", copy=True) if _numeric(line.get_ydata()) else None
            if y is None or not np.isfinite(y).any():
                continue
            name = line.get_label()
            name = "Linie" if not name or name.startswith("_") else name
            seen = y[np.isfinite(y)]
            lines.append(f"  {name}: {len(seen)} Punkte, erster {_short(seen[0])}, letzter {_short(seen[-1])}, "
                         f"kleinster {_short(seen.min())}, größter {_short(seen.max())}"
                         + (", außerhalb des Ausschnitts" if _out_of_sight(axes, line, y) else ""))
        bars, lying = _bars(axes)
        if bars:
            sizes = [bar.get_width() if lying else bar.get_height() for bar in bars]
            lines.append(f"  {len(bars)} Balken, kleinster {_short(min(sizes))}, größter {_short(max(sizes))}")
        for cloud in axes.collections[:6]:
            offsets = getattr(cloud, "get_offsets", lambda: [])()
            if len(offsets) > 1:
                lines.append(f"  {len(offsets)} Punkte in der Fläche")
        for image in axes.images[:2]:
            data = np.ma.asarray(image.get_array())
            if data.ndim == 2 and data.size:
                lines.append(f"  Feld {data.shape[0]} × {data.shape[1]}, kleinster {_short(data.min())}, "
                             f"größter {_short(data.max())}")
    return "\n".join(lines)[:3000]


def _out_of_sight(axes, line, y):
    """Whether none of a line's points is within the part of the axes that the picture shows."""
    if line.get_transform() != axes.transData:
        return False
    x = np.asarray(line.get_xdata(orig=False), dtype="float64")
    (left, right), (bottom, top) = sorted(axes.get_xlim()), sorted(axes.get_ylim())
    return x.shape == y.shape and not ((x >= left) & (x <= right) & (y >= bottom) & (y <= top)).any()


def _numeric(values):
    try:
        np.asarray(values, dtype="float64")
        return True
    except (TypeError, ValueError):
        return False


# --- showing -------------------------------------------------------------------------------------------------

def show(value, title=None):
    """Put a table, a chart or a text onto the page. The value of the script's last line comes there by itself."""
    if value is None:
        return
    if isinstance(value, (pd.DataFrame, pd.Series)):
        if value.shape[0] == 0:
            _page.text((title + ": " if title else "") + "leere Tabelle\n")
        else:
            _page.add(_table(value, title))
        return
    if isinstance(value, pd.Index) or (isinstance(value, np.ndarray) and value.ndim == 1 and len(value) > 1):
        _page.add(_table(pd.Series(value, name="Wert"), title))
        return
    if isinstance(value, np.ndarray) and value.ndim == 2:
        _page.add(_table(pd.DataFrame(value), title))
        return
    if hasattr(value, "_asdict"):  # what the tests of scipy answer
        value = value._asdict()
    if isinstance(value, dict) and value and all(_scalar(v) for v in value.values()):
        _page.add(_table(pd.Series(value, name="Wert", dtype="object"), title))
        return
    figure = _figure_of(value)
    if figure is not None:
        _picture(figure)
        return
    if hasattr(value, "tables") and hasattr(value, "as_text"):  # a statsmodels summary
        _page.text(value.as_text() + "\n")
        return
    if isinstance(value, (float, np.floating)):
        text = f"{value:.6g}"
    else:
        text = str(value)
    _page.text((title + ": " if title else "") + text + "\n")


def _display(*values, **_):
    """The name notebooks have for it."""
    for value in values:
        show(value)


def _tabular(value):
    return isinstance(value, (pd.DataFrame, pd.Series)) or hasattr(value, "_asdict") and all(map(_scalar, value._asdict().values()))


def _print(*values, sep=" ", end="\n", file=None, flush=False):
    """A printed table becomes one the user can read and sort; everything else is printed as always."""
    if file is not None or not any(map(_tabular, values)):
        builtins.print(*values, sep=sep, end=end, file=file, flush=flush)
        return
    words = []
    for value in values:
        if _tabular(value):
            if words:
                builtins.print(*words, sep=sep)
            words = []
            show(value)
        else:
            words.append(value)
    if words:
        builtins.print(*words, sep=sep, end=end)


def _scalar(value):
    return value is None or isinstance(value, (str, bool, numbers.Number, datetime.date, pd.Timestamp))


def _figure_of(value):
    if "matplotlib" not in sys.modules:
        return None
    from matplotlib.axes import Axes
    from matplotlib.figure import Figure
    if isinstance(value, Figure):
        return value
    if isinstance(value, Axes):
        return value.figure
    if isinstance(value, np.ndarray) and value.size and isinstance(value.flat[0], Axes):
        return value.flat[0].figure
    return None


def _drawn(value):
    """What drawing calls return as their value: the chart itself is shown anyway."""
    if "matplotlib" not in sys.modules:
        return False
    from matplotlib.artist import Artist
    from matplotlib.container import Container
    if isinstance(value, (Artist, Container)):
        return True
    if isinstance(value, np.ndarray) and value.size:
        return isinstance(value.flat[0], Artist)
    if isinstance(value, (list, tuple)) and value:
        return any(_drawn(one) for one in value)
    return False


# --- running -------------------------------------------------------------------------------------------------

def _namespace():
    space = types.ModuleType("__main__").__dict__
    space.update({"__builtins__": builtins, "desk": desk, "show": show, "display": _display, "print": _print, "np": np, "pd": pd})
    return space


def _fresh():
    """What a script can change beyond its own names is as it was: a result never depends on what ran before."""
    warnings.resetwarnings()
    for boring in (DeprecationWarning, FutureWarning, PendingDeprecationWarning):
        warnings.simplefilter("ignore", boring)
    warnings.filterwarnings("ignore", message=".*layout engine")
    random.seed(1)
    np.random.seed(1)
    np.seterr(**_ERRORS)
    np.set_printoptions(legacy="1.25")  # 0.5 and not np.float64(0.5)
    decimal.setcontext(_DECIMAL.copy())
    sys.setrecursionlimit(_DEPTH)
    vars(desk).update(_DESK)
    pd.reset_option("^(?!plotting)")  # those would load matplotlib; see _style
    pd.set_option("display.width", 160, "display.max_columns", 20, "display.max_rows", 60)


def _uses(tree, package):
    for node in ast.walk(tree):
        if isinstance(node, ast.Import) and any(a.name.split(".")[0] == package for a in node.names):
            return True
        if isinstance(node, ast.ImportFrom) and (node.module or "").split(".")[0] == package:
            return True
        if package == "matplotlib" and (isinstance(node, ast.Attribute) and node.attr in ("plot", "hist", "boxplot")
                                        or isinstance(node, ast.Name) and node.id == "plt"):
            return True
    return False


def _silent_boosting():
    """LightGBM reports on every training; nobody who asked for a forecast wants to read that."""
    import lightgbm

    class Silent:
        info = staticmethod(lambda text: None)
        warning = staticmethod(lambda text: _page and _page.note(text))
    lightgbm.register_logger(Silent())


def _place(failure):
    """The lines of the script that led to the failure; the inside of the libraries helps nobody."""
    lines = []
    for frame in traceback.extract_tb(failure.__traceback__):
        if frame.filename == SCRIPT:
            lines.append(f"Zeile {frame.lineno}: {(frame.line or '').strip()}")
    return lines[-MOST_PLACES:]


def _message(failure):
    if isinstance(failure, desk.DataError):
        return str(failure)
    if isinstance(failure, ModuleNotFoundError):
        return (f"Das Paket {failure.name} gibt es hier nicht. Vorhanden sind numpy, pandas, scipy, statsmodels, "
                "sklearn, lightgbm und matplotlib.")
    text = "".join(traceback.format_exception_only(type(failure), failure)).strip()
    return text[:2000] + _hint(failure)


def _hint(failure):
    """What there is instead of the name a script got wrong: saves it a run that only looks."""
    if isinstance(failure, KeyError):
        frame = failure.__traceback__
        holder = None
        while frame is not None:
            inside = frame.tb_frame.f_locals.get("self")
            if frame.tb_frame.f_code.co_filename != SCRIPT and isinstance(inside, (pd.DataFrame, pd.Series, pd.Index)):
                holder = inside if holder is None or isinstance(holder, pd.Index) else holder
            frame = frame.tb_next
        if isinstance(holder, pd.DataFrame):
            return _listed("Die Tabelle hat die Spalten", holder.columns)
        if holder is not None and len(holder):
            return _listed("Es gibt", holder.index if isinstance(holder, pd.Series) else holder)
    if isinstance(failure, AttributeError):
        if isinstance(failure.obj, pd.DataFrame):
            return _listed("Die Tabelle hat die Spalten", failure.obj.columns)
        if failure.obj is desk:
            return _listed("desk hat", desk.__all__)
    if isinstance(failure, TypeError):
        called = re.match(r"(\w+)\(\) ", str(failure))
        if called and called[1] in desk.__all__:
            import inspect
            return f"\nEs heißt desk.{called[1]}{inspect.signature(getattr(desk, called[1]))}."
    return ""


def _listed(what, names):
    listed = ", ".join(_name(name) for name in names[:40])
    return f"\n{what}: {listed[:900]}" + (" …" if len(names) > 40 or len(listed) > 900 else "")


def run(code, settings):
    """Runs one script and returns everything it showed, as JSON."""
    global _page
    settings = json.loads(settings)
    page = _page = _Page(settings["look"])
    desk._begin(settings)
    result = {"end": "ok", "error": "", "place": [], "parts": page.parts, "notes": page.notes}
    out, err = sys.stdout, sys.stderr
    started = time.perf_counter()
    space = _namespace()
    _fresh()
    warnings.showwarning = lambda message, category, *_: page.note(f"{category.__name__}: {message}")
    try:
        sys.stdout, sys.stderr = _Out(False), _Out(True)
        linecache.cache[SCRIPT] = (len(code), None, [line + "\n" for line in code.splitlines()], SCRIPT)
        tree = ast.parse(code, SCRIPT)
        if _uses(tree, "matplotlib"):
            _german_numbers()
            space["plt"] = _style(page.look)
        if _uses(tree, "lightgbm"):
            _silent_boosting()
        last = tree.body.pop() if tree.body and isinstance(tree.body[-1], ast.Expr) else None
        exec(compile(tree, SCRIPT, "exec"), space)
        if last is not None:
            value = eval(compile(ast.Expression(last.value), SCRIPT, "eval"), space)
            if not _drawn(value):
                show(value)
            del value
        _show_open()
    except SystemExit:
        _show_open()
    except KeyboardInterrupt as stopped:
        result.update(end="time", place=_place(stopped))
    except MemoryError as full:
        result.update(end="memory", place=_place(full))
    except SyntaxError as failure:
        result.update(end="error", error=_message(failure),
                      place=[f"Zeile {failure.lineno}: {(failure.text or '').strip()}"] if failure.lineno else [])
    except BaseException as failure:
        # What data there is not says the message; a line of code beside it would help nobody.
        result.update(end="error", error=_message(failure), place=[] if isinstance(failure, desk.DataError) else _place(failure))
    finally:
        sys.stdout, sys.stderr = out, err
        _page = None
        space.clear()
        if "matplotlib.pyplot" in sys.modules:
            sys.modules["matplotlib.pyplot"].close("all")
        sys.last_exc = sys.last_value = sys.last_traceback = None
    if desk._remarks:
        above = page.parts[-1]["text"] if page.parts and page.parts[-1]["kind"] == "text" else ""
        page.text(("" if not above else "\n" if above.endswith("\n") else "\n\n") + "\n".join(desk._remarks) + "\n")
    for part in page.parts:
        if part["kind"] == "text":
            part["text"] = _german(part["text"])
    result.update(seconds=round(max(0.0, time.perf_counter() - started - desk._waited), 3), cut=page.cut)
    answer = json.dumps(result, ensure_ascii=False, allow_nan=False)
    page.parts = []
    gc.collect()
    return answer
