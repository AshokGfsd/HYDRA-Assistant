"""Stateless, bounded analysis of a manually supplied practice position.
No remote game integration, screen control, or arbitrary UCI commands.
"""
import os
import re
import shutil
import chess
import chess.engine

MAX_MOVES = 200
UCI = re.compile(r"[a-h][1-8][a-h][1-8][qrbn]?\Z")

def engine_path():
    return shutil.which("stockfish") or ("/usr/games/stockfish" if os.path.isfile("/usr/games/stockfish") and os.access("/usr/games/stockfish", os.X_OK) else None)

def parse_position(fen, moves):
    if not isinstance(fen,str) or not 1<=len(fen)<=160:
        raise ValueError("invalid FEN")
    if fen == "startpos":
        board = chess.Board()
    else:
        if len(fen.split()) != 6 or any(ord(c)<32 or ord(c)>126 for c in fen):
            raise ValueError("six-field standard FEN required")
        board = chess.Board(fen)
    if not board.is_valid() or board.halfmove_clock>1000 or board.fullmove_number>1000:
        raise ValueError("invalid standard chess position")
    if not isinstance(moves,list) or len(moves)>MAX_MOVES:
        raise ValueError("invalid move history")
    for move in moves:
        if board.is_game_over() or not isinstance(move,str) or not UCI.fullmatch(move):
            raise ValueError("invalid history")
        parsed = chess.Move.from_uci(move)
        if parsed not in board.legal_moves:
            raise ValueError("illegal history move")
        board.push(parsed)
    return board

def suggest(board):
    path = engine_path()
    if not path:
        raise RuntimeError("Stockfish not installed")
    engine = chess.engine.SimpleEngine.popen_uci([path], timeout=4)
    try:
        engine.configure({"Threads":1,"Hash":32})
        result = engine.play(board,chess.engine.Limit(time=0.7,depth=16),info=chess.engine.INFO_NONE)
        if result.move is None or result.move not in board.legal_moves:
            raise RuntimeError("engine returned no legal move")
        return result.move
    finally:
        try:
            engine.quit()
        finally:
            engine.close()

def practice(obj):
    if not isinstance(obj,dict) or set(obj)!={"fen","moves","op","move"}:
        raise ValueError("invalid chess request")
    fen,moves,op,move = (obj[k] for k in ("fen","moves","op","move"))
    if op not in ("position","move","analyze") or not isinstance(move,str):
        raise ValueError("invalid operation")
    if op!="move" and move:
        raise ValueError("unexpected move")
    board = parse_position(fen,moves)
    last_san = ""
    if op=="move":
        if len(moves)>=MAX_MOVES or board.is_game_over() or not UCI.fullmatch(move):
            raise ValueError("game ended or invalid move")
        parsed = chess.Move.from_uci(move)
        if parsed not in board.legal_moves:
            raise ValueError("illegal move")
        last_san = board.san(parsed)
        board.push(parsed)
        moves = moves+[move]
    outcome = board.outcome(claim_draw=False)
    capped = len(moves)>=MAX_MOVES
    legal = [] if outcome or capped else sorted(m.uci() for m in board.legal_moves)
    suggestion = ""
    suggestion_san = ""
    if op=="analyze" and legal:
        chosen = suggest(board)
        suggestion,suggestion_san = chosen.uci(),board.san(chosen)
    status = ("Game over: "+outcome.result()+" · "+outcome.termination.name.lower().replace("_"," ")) if outcome else (
        "Practice history limit reached. Start a new position." if capped else ("White" if board.turn else "Black")+" to move"+(" · Check" if board.is_check() else ""))
    return {"fen":board.fen(),"moves":moves,"legal":legal,"status":status,
            "suggestion":suggestion,"suggestion_san":suggestion_san,"last_san":last_san}
