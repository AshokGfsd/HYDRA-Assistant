import base64
import unittest
from gateway import validate_vision

def jpeg(w=120,h=80):
    # Minimal frame header for the preflight parser; not a decodable test image.
    return b"\xff\xd8\xff\xc0\x00\x0b\x08"+h.to_bytes(2,"big")+w.to_bytes(2,"big")+b"\x01\x01\x11\x00\xff\xd9"
def payload(raw,question="What is visible?"):
    return {"image":base64.b64encode(raw).decode(),"question":question}

class VisionPolicy(unittest.TestCase):
    def test_valid_header(self):
        self.assertEqual(validate_vision(payload(jpeg()))[1],"What is visible?")
    def test_invalid_encoding(self):
        with self.assertRaises(ValueError):validate_vision({"image":"!"*50,"question":"test"})
    def test_not_jpeg(self):
        with self.assertRaises(ValueError):validate_vision(payload(b"not a JPEG"*5))
    def test_dimensions(self):
        with self.assertRaises(ValueError):validate_vision(payload(jpeg(2000,800)))
    def test_empty_question(self):
        with self.assertRaises(ValueError):validate_vision(payload(jpeg()," "))
    def test_extra_fields(self):
        with self.assertRaises(ValueError):validate_vision(dict(payload(jpeg()),tool="click"))
    def test_body_limit(self):
        with self.assertRaises(ValueError):validate_vision(payload(b"\xff\xd8"+b"A"*1000000+b"\xff\xd9"))
