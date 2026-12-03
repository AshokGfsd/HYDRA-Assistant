import unittest, json, base64
from conversation import informational, validate_route, route
from gateway import speech_bias
from unittest.mock import patch, MagicMock
class ConversationTests(unittest.TestCase):
    def test_questions(self):
        for t in ("What is YouTube?","How do I open YouTube?","Enna panra?","Explain JavaScript"):
            self.assertTrue(informational(t))
    def test_command(self):
        self.assertFalse(informational("Open YouTube"))
        self.assertFalse(informational("Can you open YouTube for me?"))
    def test_question_cannot_plan(self):
        self.assertEqual("clarify",validate_route({"mode":"action","reply":""},True)["mode"])
    def test_direct_chat(self):
        self.assertEqual("Hello",validate_route({"mode":"chat","reply":"Hello"})["reply"])
    def test_unknown(self):
        with self.assertRaises(ValueError):validate_route({"mode":"shell","reply":""})
    def test_model_chat(self):
        r=MagicMock();r.__enter__.return_value.read.return_value=json.dumps({"message":{"content":json.dumps({"mode":"chat","reply":"YouTube is a video platform."})}}).encode()
        with patch("conversation.urllib.request.urlopen",return_value=r) as m:
            self.assertEqual("chat",route("What is YouTube?","","model")["mode"])
            self.assertEqual(1,m.call_count)
    def test_bias(self):
        self.assertEqual(["YouTube","தமிழ்"],speech_bias(base64.b64encode(json.dumps(["YouTube","தமிழ்"]).encode()).decode()))
        with self.assertRaises(ValueError):speech_bias(base64.b64encode(json.dumps(["x"*61]).encode()).decode())
if __name__=="__main__":unittest.main()
