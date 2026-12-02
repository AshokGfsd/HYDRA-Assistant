import unittest
from chess_practice import practice, engine_path

def call(fen="startpos",moves=None,op="position",move=""):
    return practice({"fen":fen,"moves":moves or [],"op":op,"move":move})

class ChessPracticeTests(unittest.TestCase):
    def test_start(self):
        r=call()
        self.assertEqual(len(r["legal"]),20)
        self.assertIn("e2e4",r["legal"])
    def test_move(self):
        r=call(op="move",move="e2e4")
        self.assertEqual(r["moves"],["e2e4"])
        self.assertEqual(r["last_san"],"e4")
        self.assertIn("e7e5",r["legal"])
    def test_illegal_move(self):
        with self.assertRaises(ValueError):call(op="move",move="e2e5")
    def test_illegal_history(self):
        with self.assertRaises(ValueError):call(moves=["e2e4","e4e5"])
    def test_invalid_position(self):
        with self.assertRaises(ValueError):call(fen="8/8/8/8/8/8/8/8 w - - 0 1")
    def test_promotion(self):
        r=call("7k/P7/8/8/8/8/8/7K w - - 0 1")
        self.assertTrue(all("a7a8"+p in r["legal"] for p in "qrbn"))
    def test_castling(self):
        r=call("r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1")
        self.assertIn("e1g1",r["legal"])
    def test_en_passant(self):
        r=call(moves=["e2e4","a7a6","e4e5","d7d5"])
        self.assertIn("e5d6",r["legal"])
    def test_mate(self):
        r=call(moves=["f2f3","e7e5","g2g4","d8h4"])
        self.assertEqual(r["legal"],[])
        self.assertIn("checkmate",r["status"])
    def test_reject_extra_fields(self):
        with self.assertRaises(ValueError):practice({"fen":"startpos","moves":[],"op":"position","move":"","command":"quit"})
    def test_real_stockfish(self):
        self.assertIsNotNone(engine_path(),"Install Stockfish for integration test")
        r=call(op="analyze")
        self.assertIn(r["suggestion"],r["legal"])
        self.assertTrue(r["suggestion_san"])
        applied=call(op="move",move=r["suggestion"])
        self.assertEqual(applied["moves"],[r["suggestion"]])
