"""The program's own part inside the interpreter: runs one script and collects what it shows.

A script runs in a fresh namespace every time, so what a result shows depends on its code and on the data of
the moment and on nothing that ran before. What it prints, the tables and the charts are kept in the order in
which they appeared.
"""
import ast
import base64
import builtins
import datetime
import gc
import io
import json
import linecache
import math
import numbers
import random
import re
import sys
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
MONTHS = {"Mar": "Mär", "May": "Mai", "Oct": "Okt", "Dec": "Dez", "January": "Januar", "February": "Februar",
          "March": "März", "June": "Juni", "July": "Juli", "October": "Oktober", "December": "Dezember"}

# The page the running script writes on.
_page = None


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


# --- tables --------------------------------------------------------------------------------------------------

def _plain(value):
    """One cell as JSON knows it. Numbers that are none, and missing values, are empty."""
    if value is None or value is pd.NaT or value is pd.NA:
        return None
    if isinstance(value, (bool, np.bool_)):
        return bool(value)
    if isinstance(value, numbers.Integral):
        return int(value)
    if isinstance(value, numbers.Real):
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
        return f"{number:.4g}".replace(".", ",")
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
    values = [v for v in series.head(200) if v is not None and v is not pd.NaT and v == v]
    if values and all(isinstance(v, numbers.Real) and not isinstance(v, bool) for v in values):
        return "number"
    return "text"


def _digits(values):
    """How many decimals a column needs: as few as keep neighbouring values apart, at most four for small ones."""
    known = [abs(v) for v in values if isinstance(v, float) and v == v]
    if not known or all(v == int(v) for v in known if v < 1e15):
        return 0
    middle = sorted(known)[len(known) // 2]
    if middle >= 1000:
        return 0 if middle >= 100_000 else 1
    if middle >= 1:
        return 2
    if middle >= 0.01:
        return 4
    return 6


def _table(value, title):
    frame = value.to_frame() if isinstance(value, pd.Series) else value
    if isinstance(value, pd.Series) and value.name is None:
        frame.columns = ["Wert"]
    rows, columns = frame.shape
    shown = frame.iloc[:MOST_ROWS, :MOST_COLUMNS]
    plain_index = isinstance(shown.index, pd.RangeIndex) and shown.index.name is None
    names, kinds, content = [], [], []
    if not plain_index:
        for level in range(shown.index.nlevels):
            values = shown.index.get_level_values(level)
            names.append(_name(shown.index.names[level]) if shown.index.names[level] is not None else "")
            kinds.append(_kind(pd.Series(values)))
            content.append([_plain(v) for v in values])
    for position in range(shown.shape[1]):
        column = shown.iloc[:, position]
        names.append(_name(shown.columns[position]))
        kinds.append(_kind(column))
        content.append([_plain(v) for v in column])
    heads = [{"name": n, "kind": k, "digits": _digits(c) if k == "number" else 0}
             for n, k, c in zip(names, kinds, content)]
    return {"kind": "table", "title": title or "", "columns": heads,
            "rows": [list(row) for row in zip(*content)] if content else [],
            "index": 0 if plain_index else shown.index.nlevels,
            "moreRows": max(0, rows - MOST_ROWS), "moreColumns": max(0, columns - MOST_COLUMNS)}


# --- charts --------------------------------------------------------------------------------------------------

def _style(look):
    """The colours of the program and quiet axes, set before every run because a script may change them."""
    import matplotlib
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
        "date.autoformatter.year": "%Y", "date.autoformatter.month": "%m.%Y",
        "date.autoformatter.day": "%d.%m.%y", "date.autoformatter.hour": "%d.%m. %H:%M",
        "date.autoformatter.minute": "%d.%m. %H:%M",
    })
    import matplotlib.pyplot as plt
    plt.close("all")
    plt.show = _show_open
    matplotlib.figure.Figure.show = lambda figure, *_, **__: _picture(figure)


def _mix(first, second, share):
    """The colour that lies the given share of the way from the first to the second."""
    a, b = (tuple(int(c[i:i + 2], 16) for i in (1, 3, 5)) for c in (first, second))
    return "#" + "".join(f"{round(x + (y - x) * share):02x}" for x, y in zip(a, b))


def _scale(name, colours):
    """One hue for more and less, two around a grey middle for up and down: the scales of the heat maps."""
    import matplotlib
    from matplotlib.colors import LinearSegmentedColormap
    matplotlib.colormaps.register(LinearSegmentedColormap.from_list(name, colours), force=True)


def _german_numbers():
    """The interpreter knows no German locale; the few places that ask for one get its signs from here."""
    import locale
    locale._override_localeconv = {"decimal_point": ",", "thousands_sep": ".", "grouping": [3, 3, 0]}


def _german_months(axis):
    """Dates have no such place, so an axis of dates gets the German months when it writes its labels."""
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
    width, height = figure.get_size_inches()
    # A chart wider than its page is scaled down there, its letters too: so it is drawn closer to the page's width.
    fits = min(max(width, 3), max(page.look["width"] / 100 * 1.25, min(width, 20) * 0.6))
    height = min(max(height * max(fits / width, 0.75), 2), 24)
    figure.set_size_inches(fits, height)
    store = io.BytesIO()
    figure.savefig(store, format="png", dpi=200, facecolor=figure.get_facecolor())
    title = figure.get_suptitle() or next((_title(a) for a in figure.axes if _title(a)), "")
    page.add({"kind": "picture", "title": title, "about": _about(figure),
              "png": base64.b64encode(store.getvalue()).decode("ascii")})
    plt.close(figure)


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
    _german_months(axes.xaxis)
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
                         f"kleinster {_short(seen.min())}, größter {_short(seen.max())}")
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
    if isinstance(value, dict) and value and all(_scalar(v) for v in value.values()):
        _page.add(_table(pd.Series(value, name="Wert"), title))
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
    space.update({"__builtins__": builtins, "desk": desk, "show": show, "display": _display, "np": np, "pd": pd})
    return space


def _uses(tree, package):
    for node in ast.walk(tree):
        if isinstance(node, ast.Import) and any(a.name.split(".")[0] == package for a in node.names):
            return True
        if isinstance(node, ast.ImportFrom) and (node.module or "").split(".")[0] == package:
            return True
        if isinstance(node, ast.Attribute) and node.attr in ("plot", "hist", "boxplot") and package == "matplotlib":
            return True
    return False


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
    return text[:2000]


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
    warnings.resetwarnings()
    for boring in (DeprecationWarning, FutureWarning, PendingDeprecationWarning):
        warnings.simplefilter("ignore", boring)
    warnings.showwarning = lambda message, category, *_: page.note(f"{category.__name__}: {message}")
    random.seed(1)
    np.random.seed(1)
    try:
        sys.stdout, sys.stderr = _Out(False), _Out(True)
        pd.reset_option("^display")
        pd.set_option("display.width", 160, "display.max_columns", 20, "display.max_rows", 60)
        linecache.cache[SCRIPT] = (len(code), None, [line + "\n" for line in code.splitlines()], SCRIPT)
        tree = ast.parse(code, SCRIPT)
        if _uses(tree, "matplotlib"):
            _german_numbers()
            _style(page.look)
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
        result.update(end="error", error=_message(failure), place=_place(failure))
    finally:
        sys.stdout, sys.stderr = out, err
        _page = None
        space.clear()
        if "matplotlib.pyplot" in sys.modules:
            sys.modules["matplotlib.pyplot"].close("all")
        sys.last_exc = sys.last_value = sys.last_traceback = None
    result.update(seconds=round(max(0.0, time.perf_counter() - started - desk._waited), 3), cut=page.cut)
    answer = json.dumps(result, ensure_ascii=False, allow_nan=False)
    page.parts = []
    gc.collect()
    return answer
