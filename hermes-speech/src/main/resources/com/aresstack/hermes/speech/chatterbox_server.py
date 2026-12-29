"""Hermes' lifelike voice: Chatterbox Multilingual (Resemble AI) on the graphics card.

Started by Hermes with the Python of ~/.hermes/tts. Listens on loopback only and keeps the model loaded:

    POST /speak   {"text": "...", "language": "de", "reference": "<recording or empty>", "cfg_weight": 0.5}
                  ->  16-bit mono WAV
    GET  /        ->  {"status": "ready", "sample_rate": ...}

"reference" is a recording whose voice is to be spoken with; empty means the model's own voice. The speaker can
change from one request to the next, so Hermes can switch voices without restarting anything.

Arguments: port, the process id of Hermes. The server ends itself when Hermes is gone, however Hermes ended, so
the model never stays in graphics memory without anyone using it.
"""
import ctypes
import io
import json
import os
import sys
import threading
import wave
from http.server import BaseHTTPRequestHandler, HTTPServer

import numpy as np
import torch
from chatterbox.mtl_tts import ChatterboxMultilingualTTS

PORT = int(sys.argv[1])
PARENT = int(sys.argv[2])
def end_with_parent():
    synchronize = 0x00100000
    handle = ctypes.windll.kernel32.OpenProcess(synchronize, False, PARENT)
    if handle:
        ctypes.windll.kernel32.WaitForSingleObject(handle, 0xFFFFFFFF)
    os._exit(0)


threading.Thread(target=end_with_parent, daemon=True).start()

MODEL = ChatterboxMultilingualTTS.from_pretrained(device="cuda")


OWN_VOICE = MODEL.conds
speaker = ""


def speak_as(reference):
    """Takes over the voice of the recording; computing that costs a moment, so only when the speaker changes."""
    global speaker
    if reference == speaker:
        return
    if reference:
        MODEL.prepare_conditionals(reference)
    else:
        MODEL.conds = OWN_VOICE
    speaker = reference


def synthesize(text, language, reference="", cfg_weight=0.5):
    speak_as(reference)
    with torch.inference_mode():
        audio = MODEL.generate(text, language_id=language, cfg_weight=cfg_weight)
    samples = np.clip(audio.squeeze().detach().float().cpu().numpy(), -1.0, 1.0)
    out = io.BytesIO()
    with wave.open(out, "wb") as wav:
        wav.setnchannels(1)
        wav.setsampwidth(2)
        wav.setframerate(MODEL.sr)
        wav.writeframes((samples * 32767).astype("<i2").tobytes())
    return out.getvalue()


class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        self.reply(200, "application/json", json.dumps({"status": "ready", "sample_rate": MODEL.sr}).encode())

    def do_POST(self):
        try:
            request = json.loads(self.rfile.read(int(self.headers.get("Content-Length", "0"))).decode("utf-8"))
            self.reply(200, "audio/wav", synthesize(request["text"], request.get("language", "de"),
                                                     request.get("reference", ""),
                                                     float(request.get("cfg_weight", 0.5))))
        except Exception as failure:  # the caller needs the reason, the server keeps running
            self.reply(500, "text/plain; charset=utf-8", str(failure).encode("utf-8"))

    def reply(self, status, content_type, body):
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, *ignored):
        pass


# The first sentence after loading is much slower than every later one; spend it here.
synthesize("Bereit.", "de")
print("READY", flush=True)
HTTPServer(("127.0.0.1", PORT), Handler).serve_forever()
