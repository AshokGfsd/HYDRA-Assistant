import unittest
from gateway import validate_plan, direct_media_plan, normalize_plan, plan_request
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
    def test_compound_media(self):
        for request in ("Open YouTube and play the Rathinamo song","Search YouTube for Rathinamo song","Play the Rathinamo song on YouTube"):
            result=plan_request(request)
            self.assertEqual(1,len(result["steps"]))
            self.assertEqual("youtube_search",result["steps"][0]["tool"])
            self.assertIn("Rathinamo",result["steps"][0]["target"])
    def test_no_silent_drop(self):
        for request in ("Open YouTube and play Rathinamo and increase volume","Don't open YouTube and play Rathinamo","How do I search YouTube for music?","Open YouTube and play Rathinamo then lock the phone"):
            self.assertIsNone(direct_media_plan(request))
    def test_redundant_launch(self):
        plan={"reply":"","steps":[step("volume_up"),step("open_app","YouTube"),step("youtube_search","Rathinamo")]}
        self.assertEqual(["volume_up","youtube_search"],[s["tool"] for s in validate_plan(normalize_plan(plan))["steps"]])
    def test_other_launch_still_rejected(self):
        plan={"reply":"","steps":[step("open_app","WhatsApp"),step("youtube_search","Rathinamo")]}
        with self.assertRaises(ValueError):validate_plan(normalize_plan(plan))
    def test_bad_args_still_rejected(self):
        plan={"reply":"","steps":[step("open_app","YouTube","unexpected"),step("youtube_search","song")]}
        with self.assertRaises(ValueError):validate_plan(normalize_plan(plan))
    def test_invalid_model_retry(self):
        import json
        from unittest.mock import patch, MagicMock
        bad={"reply":"","steps":[step("open_app","WhatsApp"),step("lock")]}
        good={"reply":"Please clarify.","steps":[]}
        def response(plan):
            r=MagicMock()
            r.__enter__.return_value.read.return_value=json.dumps({"message":{"content":json.dumps(plan)}}).encode()
            return r
        with patch("gateway.urllib.request.urlopen",side_effect=[response(bad),response(good)]) as mock:
            self.assertEqual(good,plan_request("A complex request"))
            self.assertEqual(2,mock.call_count)
    def test_planner_context_budget(self):
        import json
        from unittest.mock import patch, MagicMock
        r=MagicMock()
        r.__enter__.return_value.read.return_value=json.dumps({"message":{"content":json.dumps({"reply":"OK","steps":[]})}}).encode()
        with patch("gateway.urllib.request.urlopen",return_value=r) as mock:
            plan_request("What can you do?")
            body=json.loads(mock.call_args.args[0].data)
            self.assertEqual(3072,body["options"]["num_ctx"])
            self.assertIn("No arbitrary taps",body["messages"][0]["content"])
    def test_invalid_twice_safe(self):
        from unittest.mock import patch, MagicMock
        import json
        r=MagicMock()
        r.__enter__.return_value.read.return_value=json.dumps({"message":{"content":"invalid json"}}).encode()
        with patch("gateway.urllib.request.urlopen",return_value=r) as mock:
            self.assertEqual([],plan_request("A complex request")["steps"])
            self.assertEqual(2,mock.call_count)
class ScreenPlanPolicy(unittest.TestCase):
    def test_screen_tools_need_capability(self):
        plan={"reply":"","steps":[step("open_app","Settings"),step("screen_tap","Battery")]}
        with self.assertRaises(ValueError):validate_plan(plan)
        self.assertEqual(2,len(validate_plan(plan,True)["steps"]))
    def test_launch_then_screen_only(self):
        with self.assertRaises(ValueError):validate_plan({"reply":"","steps":[step("open_app","YouTube"),step("lock")]},True)
        with self.assertRaises(ValueError):validate_plan({"reply":"","steps":[step("screen_home"),step("screen_tap","x")]},True)
    def test_screen_args(self):
        with self.assertRaises(ValueError):validate_plan({"reply":"","steps":[step("screen_scroll","sideways")]},True)
        with self.assertRaises(ValueError):validate_plan({"reply":"","steps":[step("screen_type","","")]},True)
        with self.assertRaises(ValueError):validate_plan({"reply":"","steps":[step("screen_back","x")]},True)
        self.assertEqual(1,len(validate_plan({"reply":"","steps":[step("screen_scroll","down","Battery")]},True)["steps"]))
    def test_six_steps_with_screen(self):
        steps=[step("volume_up"),step("open_app","YouTube"),step("screen_tap","Search"),step("screen_type","","rathinamo"),step("play_result","rathinamo"),step("screen_back")]
        self.assertEqual(6,len(validate_plan({"reply":"","steps":steps},True)["steps"]))
        with self.assertRaises(ValueError):validate_plan({"reply":"","steps":steps+[step("volume_up")]},True)
    def test_fast_play_with_screen(self):
        self.assertEqual(["youtube_search","play_result"],[s["tool"] for s in plan_request("Open YouTube and play Rathinamo song",screen=True)["steps"]])
        self.assertEqual(["youtube_search"],[s["tool"] for s in plan_request("Search YouTube for Rathinamo",screen=True)["steps"]])
        self.assertEqual(["youtube_search"],[s["tool"] for s in plan_request("Open YouTube and play Rathinamo song")["steps"]])
    def test_screen_prompt(self):
        import json
        from unittest.mock import patch, MagicMock
        r=MagicMock()
        r.__enter__.return_value.read.return_value=json.dumps({"message":{"content":json.dumps({"reply":"OK","steps":[]})}}).encode()
        with patch("gateway.urllib.request.urlopen",return_value=r) as mock:
            plan_request("Open settings and check battery usage",screen=True)
            body=json.loads(mock.call_args.args[0].data)
            self.assertIn("screen_tap",body["format"]["properties"]["steps"]["items"]["properties"]["tool"]["enum"])
            self.assertNotIn("No arbitrary taps",body["messages"][0]["content"])
if __name__=="__main__":unittest.main()
