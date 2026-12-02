import unittest
from gateway import validate_plan
def step(tool,target="",text=""):return {"tool":tool,"target":target,"text":text}
class PlanPolicy(unittest.TestCase):
    def test_order(self):self.assertEqual(2,len(validate_plan({"reply":"","steps":[step("volume_up"),step("youtube_search","song") ]})["steps"]))
    def test_unknown(self):
        with self.assertRaises(ValueError):validate_plan({"reply":"","steps":[step("shell","rm")]})
    def test_sms(self):
        with self.assertRaises(ValueError):validate_plan({"reply":"","steps":[step("sms_draft","Sam")]})
    def test_terminal(self):
        with self.assertRaises(ValueError):validate_plan({"reply":"","steps":[step("open_app","YouTube"),step("volume_up")]})
    def test_max(self):
        with self.assertRaises(ValueError):validate_plan({"reply":"","steps":[step("volume_up")]*5})
if __name__=="__main__":unittest.main()
