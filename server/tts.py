"""Optional Indic Parler-TTS backend for HYDRA. Off unless HYDRA_TTS_ENABLED=1.

Nothing generated is written to disk. Audio is kept only in a bounded in-memory LRU cache
and text is never logged. Text preparation (normalisation, language choice, sentence split)
is pure Python so it can be tested without loading the model.
"""
import hashlib, io, os, re, struct, threading
from collections import OrderedDict

TTS_ENABLED = os.getenv("HYDRA_TTS_ENABLED", "0") == "1"
TTS_MODEL = os.getenv("HYDRA_TTS_MODEL", "ai4bharat/indic-parler-tts")
TTS_MAX_CHARS = 600
CACHE_MAX_ITEMS = int(os.getenv("HYDRA_TTS_CACHE_ITEMS", "24"))
CACHE_MAX_BYTES = int(os.getenv("HYDRA_TTS_CACHE_BYTES", str(24 * 1024 * 1024)))

# Speaking style per language. Descriptions are plain English prompts that Parler models follow.
VOICES = {
    "ta": "A female speaker delivers clear, warm and natural Tamil speech at a moderate pace with close-mic recording quality.",
    "en": "A female speaker delivers clear, warm and natural Indian English speech at a moderate pace with close-mic recording quality.",
}
LANGUAGE_NAMES = {"ta": "Tamil", "en": "English"}

_TAMIL = re.compile(r"[஀-௿]")
_MARKUP = re.compile(r"[`*_#>\[\]{}|~]+")
_URL = re.compile(r"https?://\S+")
_EMOJI = re.compile("[\U0001F300-\U0001FAFF☀-➿️]+")
_SPACE = re.compile(r"\s+")
_SENTENCE = re.compile(r"[^.?!।]+[.?!।]?")


def detect_language(text):
    """Tamil script -> 'ta'. Everything else, including Tanglish, -> 'en' (see docs/KNOWN_LIMITATIONS)."""
    return "ta" if _TAMIL.search(text or "") else "en"


def normalize(text):
    """Strip markup, links and emoji so the voice reads sentences, not symbols."""
    text = _URL.sub(" ", text or "")
    text = _EMOJI.sub(" ", text)
    text = _MARKUP.sub(" ", text)
    return _SPACE.sub(" ", text).strip()[:TTS_MAX_CHARS]


def sentences(text):
    """Split normalised text into speakable chunks for sentence-by-sentence synthesis."""
    parts = [s.strip() for s in _SENTENCE.findall(text) if s.strip()]
    return parts or ([text] if text else [])


def wav_bytes(samples, rate):
    """Encode mono float samples in [-1, 1] as 16-bit PCM WAV, in memory."""
    pcm = bytearray()
    for s in samples:
        v = max(-1.0, min(1.0, float(s)))
        pcm += struct.pack("<h", int(v * 32767))
    buf = io.BytesIO()
    buf.write(b"RIFF" + struct.pack("<I", 36 + len(pcm)) + b"WAVEfmt ")
    buf.write(struct.pack("<IHHIIHH", 16, 1, 1, rate, rate * 2, 2, 16))
    buf.write(b"data" + struct.pack("<I", len(pcm)) + bytes(pcm))
    return buf.getvalue()


class AudioCache:
    """Bounded in-memory LRU. Holds audio for repeated phrases only; never persisted."""

    def __init__(self, max_items=CACHE_MAX_ITEMS, max_bytes=CACHE_MAX_BYTES):
        self.items = OrderedDict()
        self.max_items, self.max_bytes = max_items, max_bytes
        self.size = 0
        self.lock = threading.Lock()

    def key(self, lang, text):
        return hashlib.sha256(f"{lang}\x00{text}".encode()).hexdigest()

    def get(self, lang, text):
        k = self.key(lang, text)
        with self.lock:
            if k in self.items:
                self.items.move_to_end(k)
                return self.items[k]
        return None

    def put(self, lang, text, data):
        k = self.key(lang, text)
        with self.lock:
            if k in self.items:
                self.size -= len(self.items.pop(k))
            if len(data) > self.max_bytes:
                return
            self.items[k] = data
            self.size += len(data)
            while self.items and (len(self.items) > self.max_items or self.size > self.max_bytes):
                _, old = self.items.popitem(last=False)
                self.size -= len(old)


class ParlerBackend:
    """Loads the model lazily and synthesises one sentence at a time. CPU only."""

    def __init__(self, model_id=TTS_MODEL):
        self.model_id = model_id
        self.model = None
        self.tokenizer = None
        self.description_tokenizer = None
        self.rate = 0
        self.lock = threading.Lock()

    def load(self):
        with self.lock:
            if self.model is not None:
                return
            import torch
            from parler_tts import ParlerTTSForConditionalGeneration
            from transformers import AutoTokenizer
            torch.set_num_threads(int(os.getenv("HYDRA_TTS_THREADS", "2")))
            model = ParlerTTSForConditionalGeneration.from_pretrained(self.model_id).to("cpu").eval()
            self.tokenizer = AutoTokenizer.from_pretrained(self.model_id)
            self.description_tokenizer = AutoTokenizer.from_pretrained(model.config.text_encoder._name_or_path)
            self.rate = model.config.sampling_rate
            self.model = model
            self.warm()

    def warm(self):
        """One short generation so the first real reply does not pay graph start-up cost."""
        self.synthesize("வணக்கம்", "ta", warm=True)

    def synthesize(self, text, lang, warm=False):
        if self.model is None and not warm:
            self.load()
        import torch
        desc = self.description_tokenizer(VOICES[lang], return_tensors="pt")
        prompt = self.tokenizer(text, return_tensors="pt")
        with torch.inference_mode():
            out = self.model.generate(input_ids=desc.input_ids, attention_mask=desc.attention_mask,
                                      prompt_input_ids=prompt.input_ids, prompt_attention_mask=prompt.attention_mask)
        return out.float().cpu().numpy().squeeze()


BACKEND = ParlerBackend() if TTS_ENABLED else None
CACHE = AudioCache()


def speak(text, requested_lang=None):
    """Return WAV bytes for the whole text. Raises ValueError for empty input."""
    clean = normalize(text)
    if not clean:
        raise ValueError("empty text")
    lang = requested_lang if requested_lang in VOICES else detect_language(clean)
    cached = CACHE.get(lang, clean)
    if cached is not None:
        return cached
    chunks = []
    rate = None
    for part in sentences(clean):
        samples = BACKEND.synthesize(part, lang)
        rate = BACKEND.rate
        chunks.append(samples)
    import numpy as np
    data = wav_bytes(np.concatenate(chunks), rate)
    CACHE.put(lang, clean, data)
    return data
