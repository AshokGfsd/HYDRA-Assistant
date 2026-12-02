package com.hydra.assistant

/** Local rendering and response guards. Legal moves are supplied by python-chess, not the LLM. */
data class ChessPosition(
    val fen:String,val moves:List<String>,val legal:List<String>,val status:String,
    val suggestion:String="",val suggestionSan:String="",val lastSan:String=""
)
object ChessBoard {
    const val START="rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
    val uci=Regex("[a-h][1-8][a-h][1-8][qrbn]?")
    fun cells(fen:String):List<Char>{
        val ranks=fen.substringBefore(' ').split('/')
        require(ranks.size==8)
        return ranks.flatMap{rank->
            val row=mutableListOf<Char>()
            for(ch in rank){
                if(ch in '1'..'8')repeat(ch-'0'){row.add('.')}
                else{require(ch in "pnbrqkPNBRQK");row.add(ch)}
            }
            require(row.size==8);row
        }
    }
    fun square(index:Int):String{
        require(index in 0..63)
        return "${'a'+index%8}${8-index/8}"
    }
    fun destinations(legal:List<String>,from:String)=legal.filter{it.startsWith(from)}.map{it.substring(2,4)}.toSet()
    fun validate(p:ChessPosition,expected:List<String>){
        cells(p.fen)
        require(p.fen.split(' ').size==6 && p.fen.length<=160)
        require(p.moves==expected && p.moves.size<=200 && p.moves.all{uci.matches(it)})
        require(p.legal.size<=256 && p.legal.all{uci.matches(it)} && p.legal.distinct().size==p.legal.size)
        require(p.suggestion.isEmpty()||p.suggestion in p.legal)
    }
}
