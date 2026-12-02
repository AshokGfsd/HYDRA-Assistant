import unittest
from gateway import validate_plan
def plan(tool,target="",text=""):return {"reply":"","steps":[{"tool":tool,"target":target,"text":text}]}
class MediaCommunication(unittest.TestCase):
    def test_whatsapp_draft(self):self.assertEqual(validate_plan(plan("whatsapp_draft","Sam","Hello"))["steps"][0]["tool"],"whatsapp_draft")
    def test_missing_message(self):
        with self.assertRaises(ValueError):validate_plan(plan("whatsapp_draft","Sam"))
    def test_no_send(self):
        with self.assertRaises(ValueError):validate_plan(plan("whatsapp_send","Sam","Hello"))
    def test_previous(self):self.assertEqual(validate_plan(plan("media_previous"))["steps"][0]["tool"],"media_previous")
    def test_previous_arguments(self):
        with self.assertRaises(ValueError):validate_plan(plan("media_previous","song"))
