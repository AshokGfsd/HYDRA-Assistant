import unittest, struct
import tts


class TextPrep(unittest.TestCase):
    def test_tamil_script_selects_tamil(self):
        self.assertEqual("ta", tts.detect_language("நான் நல்லா இருக்கேன்"))

    def test_english_and_tanglish_select_english(self):
        self.assertEqual("en", tts.detect_language("Play next video"))
        self.assertEqual("en", tts.detect_language("naan nalla irukken"))

    def test_normalize_strips_markup_links_and_emoji(self):
        self.assertEqual("Open the link now", tts.normalize("**Open** the link https://x.example/a 🙂 now"))

    def test_normalize_bounds_length(self):
        self.assertLessEqual(len(tts.normalize("a" * 5000)), tts.TTS_MAX_CHARS)

    def test_sentences_split_on_western_and_devanagari_style_stops(self):
        self.assertEqual(["One.", "Two?", "Three!"], tts.sentences("One. Two? Three!"))
        self.assertEqual(["ஒன்று।", "இரண்டு."], tts.sentences("ஒன்று। இரண்டு."))

    def test_sentences_keep_text_without_stops(self):
        self.assertEqual(["hello there"], tts.sentences("hello there"))


class Wav(unittest.TestCase):
    def test_header_and_length(self):
        data = tts.wav_bytes([0.0, 1.0, -1.0, 2.0], 16000)
        self.assertEqual(b"RIFF", data[:4])
        self.assertEqual(b"WAVE", data[8:12])
        self.assertEqual(16000, struct.unpack("<I", data[24:28])[0])
        self.assertEqual(8, struct.unpack("<I", data[40:44])[0])  # 4 samples x 2 bytes
        self.assertEqual(32767, struct.unpack("<h", data[46:48])[0])  # clipped 1.0
        self.assertEqual(-32767, struct.unpack("<h", data[48:50])[0])  # -1.0
        self.assertEqual(32767, struct.unpack("<h", data[50:52])[0])  # clipped 2.0
        self.assertEqual(44 + 8, len(data))


class Cache(unittest.TestCase):
    def test_lru_evicts_by_item_count(self):
        c = tts.AudioCache(max_items=2, max_bytes=10**6)
        c.put("en", "a", b"1"); c.put("en", "b", b"2"); c.get("en", "a"); c.put("en", "c", b"3")
        self.assertIsNone(c.get("en", "b"))
        self.assertEqual(b"1", c.get("en", "a"))

    def test_byte_bound_and_oversize_rejected(self):
        c = tts.AudioCache(max_items=10, max_bytes=4)
        c.put("en", "a", b"xx"); c.put("en", "b", b"yy"); c.put("en", "c", b"zzzzzzzz")
        self.assertLessEqual(c.size, 4)
        self.assertIsNone(c.get("en", "c"))


class FakeBackend:
    rate = 8000
    calls = []

    def synthesize(self, text, lang, warm=False):
        FakeBackend.calls.append((text, lang))
        import numpy as np
        return np.zeros(800, dtype="float32")


class Speak(unittest.TestCase):
    def setUp(self):
        self.saved = (tts.BACKEND, tts.CACHE)
        tts.BACKEND = FakeBackend()
        tts.CACHE = tts.AudioCache()
        FakeBackend.calls = []

    def tearDown(self):
        tts.BACKEND, tts.CACHE = self.saved

    def test_speaks_each_sentence_and_returns_wav(self):
        data = tts.speak("வணக்கம். நலமா?")
        self.assertEqual(b"RIFF", data[:4])
        self.assertEqual([("வணக்கம்.", "ta"), ("நலமா?", "ta")], FakeBackend.calls)

    def test_repeat_is_served_from_cache(self):
        first = tts.speak("Hello there.")
        second = tts.speak("Hello there.")
        self.assertEqual(first, second)
        self.assertEqual(1, len(FakeBackend.calls))

    def test_explicit_language_is_respected_for_supported_codes_only(self):
        tts.speak("Hello.", "ta")
        self.assertEqual("ta", FakeBackend.calls[-1][1])
        tts.speak("Hi there.", "fr")
        self.assertEqual("en", FakeBackend.calls[-1][1])

    def test_empty_text_rejected(self):
        with self.assertRaises(ValueError):
            tts.speak("   **  ")


if __name__ == "__main__":
    unittest.main()
