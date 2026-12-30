// The interpreter's own thread. It has no way out: every address but this origin is refused by the program, and
// the only address that answers with data is /data/, where the program hands out what it wants to hand out.
import { loadPyodide } from '/pyodide/pyodide.mjs';

const BASIS = ['numpy', 'pandas', 'tzdata'];
/** Fetched and imported while nothing is asked, so that the first chart or regression does not wait. */
const AHEAD = [
    [['matplotlib'], 'import matplotlib.pyplot'],
    [['scipy'], 'import scipy.stats, scipy.optimize'],
    [['statsmodels'], 'import statsmodels.api'],
    [['scikit-learn'], 'import sklearn.ensemble, sklearn.linear_model, sklearn.cluster, sklearn.decomposition'],
];

const QUIET = { messageCallback: () => {}, errorCallback: () => {} };

let python = null;
let ready = false;
let waiting = null;
const queue = [];
let busy = false;

/** Memory grows up to the limit and not beyond; Python then raises MemoryError and stays usable. */
function limitMemory(bytes) {
    const grow = WebAssembly.Memory.prototype.grow;
    WebAssembly.Memory.prototype.grow = function (pages) {
        if (this.buffer.byteLength + pages * 65536 > bytes) throw new RangeError('memory limit');
        return grow.call(this, pages);
    };
}

/** Asks the program for data and waits for the answer: one line that says how it went, then the answer. */
function ask(name, question) {
    Atomics.store(waiting, 0, 1);
    try {
        const request = new XMLHttpRequest();
        request.open('POST', '/data/' + encodeURIComponent(name), false);
        request.setRequestHeader('Content-Type', 'application/json');
        request.send(question);
        return (request.status === 200 ? 'ok' : 'no') + '\n' + request.responseText;
    } catch (failure) {
        return 'no\nThe program did not answer.';
    } finally {
        Atomics.store(waiting, 0, 0);
    }
}

async function text(path) {
    const answer = await fetch(path);
    if (!answer.ok) throw new Error(path + ' is missing');
    return answer.text();
}

async function open(message) {
    waiting = message.waiting;
    limitMemory(message.limits.bytes);
    python = await loadPyodide({ indexURL: '/pyodide/', jsglobals: Object.create(null), stdin: () => null });
    python.setInterruptBuffer(message.interrupt);
    python.registerJsModule('_room', { ask });
    await python.loadPackage(BASIS, QUIET);
    for (const name of ['desk', 'room']) {
        python.FS.writeFile('/lib/' + name + '.py', await text('/room/' + name + '.py'));
    }
    python.runPython('import sys\nif "/lib" not in sys.path: sys.path.insert(0, "/lib")\nimport room');
    ready = true;
    postMessage({ kind: 'ready' });
}

/** One thing after the other: scripts first, and in the gaps between them the packages that are likely to come. */
async function next() {
    if (busy || !ready) return;
    const script = queue.shift();
    const likely = script ? null : AHEAD.shift();
    if (!script && !likely) return;
    busy = true;
    if (script) await perform(script);
    else await prepare(...likely);
    busy = false;
    // Lets a script in that was sent meanwhile, before the next package is fetched.
    setTimeout(next, 0);
}

async function prepare(packages, statement) {
    try {
        await python.loadPackage(packages, QUIET);
        if (!queue.length) python.runPython(statement);
    } catch (failure) {
        // Fetched again, and complained about, when a script asks for it.
    }
}

async function perform({ id, code, settings }) {
    let result;
    try {
        // pandas fetches these two by itself, without an import in the script; plt is there without one as well.
        const quietly = [];
        if (/\.(plot|hist|boxplot)\b|\bplt\./.test(code)) quietly.push('matplotlib');
        if (/spearman|kendall|interpolate|\bkde\b|density/.test(code)) quietly.push('scipy');
        if (quietly.length) await python.loadPackage(quietly, QUIET);
        await python.loadPackagesFromImports(code, QUIET);
        postMessage({ kind: 'began', id });
        const run = python.pyimport('room').run;
        result = run(code, JSON.stringify(settings));
        run.destroy();
    } catch (failure) {
        result = JSON.stringify({ end: 'error', error: String(failure), parts: [], notes: [] });
    }
    postMessage({ kind: 'done', id, result });
}

self.onmessage = async event => {
    const message = event.data;
    if (message.kind === 'open') {
        try {
            await open(message);
        } catch (failure) {
            postMessage({ kind: 'broken', text: String(failure) });
        }
        next();
    } else if (message.kind === 'run') {
        queue.push(message);
        next();
    }
};
