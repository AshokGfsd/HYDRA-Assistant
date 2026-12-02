package com.hydra.assistant
import org.junit.Assert.*
import org.junit.Test
class ChessBoardTest{
    @Test fun startBoard(){val b=ChessBoard.cells(ChessBoard.START);assertEquals(64,b.size);assertEquals('r',b.first());assertEquals('K',b[60])}
    @Test fun squareMapping(){assertEquals("a8",ChessBoard.square(0));assertEquals("h1",ChessBoard.square(63));assertEquals("e2",ChessBoard.square(52))}
    @Test fun legalTargets(){assertEquals(setOf("e3","e4"),ChessBoard.destinations(listOf("e2e3","e2e4","d2d4"),"e2"))}
    @Test(expected=IllegalArgumentException::class)fun invalidRank(){ChessBoard.cells("9/8/8/8/8/8/8/8")}
    @Test(expected=IllegalArgumentException::class)fun staleHistory(){ChessBoard.validate(ChessPosition(ChessBoard.START,listOf("e2e4"),emptyList(),"ok"),emptyList())}
    @Test(expected=IllegalArgumentException::class)fun illegalSuggestion(){ChessBoard.validate(ChessPosition(ChessBoard.START,emptyList(),listOf("e2e4"),"ok","e2e5"),emptyList())}
    @Test fun voiceShortcut(){assertEquals(Heard.Query("open chess practice"),CommandParser.parse("open chess practice",true))}
}
