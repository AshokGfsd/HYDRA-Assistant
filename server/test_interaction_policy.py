import unittest
from gateway import validate_plan
def step(tool,target="",text=""):return {"tool":tool,"target":target,"text":text}
def plan(*steps):return {"reply":"","steps":list(steps)}
class InteractionPolicy(unittest.TestCase):
    def test_search(self):self.assertEqual(validate_plan(plan(step("app_search","Example","test")))["steps"][0]["tool"],"app_search")
    def test_missing_query(self):
        with self.assertRaises(ValueError):validate_plan(plan(step("app_search","Example")))
    def test_map(self):self.assertEqual(validate_plan(plan(step("map_search","Station")))["steps"][0]["target"],"Station")
    def test_terminal(self):
        with self.assertRaises(ValueError):validate_plan(plan(step("map_search","Station"),step("volume_up")))
    def test_share(self):
        with self.assertRaises(ValueError):validate_plan(plan(step("share_draft","Example","Hello")))
        self.assertEqual(validate_plan(plan(step("share_draft","","Hello")))["steps"][0]["text"],"Hello")
    def test_calendar(self):
        with self.assertRaises(ValueError):validate_plan(plan(step("calendar_draft","Meeting","tomorrow")))
    def test_arbitrary_ui(self):
        with self.assertRaises(ValueError):validate_plan(plan(step("tap","100,200")))
