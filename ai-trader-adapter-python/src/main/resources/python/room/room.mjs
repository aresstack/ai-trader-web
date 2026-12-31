// The page beside the interpreter. Python runs in a worker, so this page always stays able to act: it measures
// the time a script really computes, asks it to stop at the limit and ends the worker if it does not.
const TICK = 100;
const GRACE = 3000;

let worker = null;
let interrupt = null;
let waiting = null;
let limits = null;
let state = 'closed';
let trouble = '';
let current = null;
const finished = new Map();

function open(settings) {
    limits = settings;
    begin();
}

function begin() {
    interrupt = new Uint8Array(new SharedArrayBuffer(1));
    waiting = new Int32Array(new SharedArrayBuffer(4));
    state = 'starting';
    trouble = '';
    const mine = new Worker('/room/worker.mjs', { type: 'module' });
    worker = mine;
    mine.onmessage = event => { if (worker === mine) receive(event.data); };
    mine.onerror = event => { if (worker === mine) broken(event.message || 'The interpreter could not be loaded.'); };
    mine.postMessage({ kind: 'open', interrupt, waiting, limits });
}

function receive(message) {
    if (message.kind === 'ready') {
        state = 'ready';
    } else if (message.kind === 'began') {
        if (current && current.id === message.id) {
            current.running = true;
            if (current.asked) interrupt[0] = 2;
        }
    } else if (message.kind === 'done') {
        if (current && current.id === message.id) finish(message.result);
    } else if (message.kind === 'broken') {
        broken(message.text);
    }
}

/** The interpreter is gone: what ran is answered, and the next run finds a new one. */
function broken(text) {
    trouble = text;
    state = 'broken';
    worker?.terminate();
    worker = null;
    if (current) finish(JSON.stringify({ end: 'broken', error: text, parts: [], notes: [] }));
}

function run(id, code, settings) {
    if (!worker) begin();
    interrupt[0] = 0;
    current = { id, spent: 0, running: false, asked: false };
    worker.postMessage({ kind: 'run', id, code, settings });
}

function finish(result) {
    finished.set(current.id, result);
    current = null;
}

/**
 * Ends the script on the user's wish, as gently as the time limit does. While it still waits for a package, the wish
 * waits with it: it would only hit the fetching of the package, and the script would run on.
 */
function stop() {
    if (current && !current.asked) {
        current.asked = true;
        current.limit = current.spent;
        if (current.running) interrupt[0] = 2;
    }
}

setInterval(() => {
    if (!current || !current.running) return;
    // Waiting for the program's data is not the script's own time.
    if (Atomics.load(waiting, 0) === 0) current.spent += TICK;
    if (!current.asked && current.spent >= limits.millis) {
        current.asked = true;
        current.limit = limits.millis;
        interrupt[0] = 2;
    } else if (current.asked && current.spent >= current.limit + GRACE) {
        worker.terminate();
        worker = null;
        finish(JSON.stringify({ end: 'time', parts: [], notes: [], killed: true }));
        begin();
    }
}, TICK);

globalThis.room = {
    open, run, stop,
    state: () => state,
    trouble: () => trouble,
    done: id => finished.has(id),
    take: id => { const result = finished.get(id); finished.delete(id); return result; },
};
