package com.hydra.assistant

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

object ChessPractice{
    fun open(ctx:Context):String{
        if(ctx.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked==true)return "Unlock your phone first."
        val intent=Intent(ctx,ChessPracticeActivity::class.java)
        val ok=if(ctx is android.app.Activity)runCatching{ctx.startActivity(intent)}.isSuccess else HydraAssistantService.launchInstalled(ctx,intent)
        return if(ok)"Opening HYDRA's private chess practice board." else "Open Agent, then Chess practice."
    }
}
class ChessPracticeActivity:ComponentActivity(){
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        StudioAppearance.initialize(this)
        setContent{
            val appearance by StudioAppearance.flow.collectAsState()
            val t=appearance.theme
            MaterialTheme(colorScheme=darkColorScheme(primary=Color(t.accent),onPrimary=Color(t.background),background=Color(t.background),surface=Color(t.surface),onSurface=Color(t.ink),onBackground=Color(t.ink),onSurfaceVariant=Color(t.muted))){
                PracticeBoard(appearance)
            }
        }
    }
    @Composable private fun PracticeBoard(appearance:StudioPreferences){
        val t=appearance.theme
        val scope=rememberCoroutineScope()
        var origin by remember{mutableStateOf("startpos")}
        var pos by remember{mutableStateOf<ChessPosition?>(null)}
        var selected by remember{mutableStateOf("")}
        var busy by remember{mutableStateOf(false)}
        var status by remember{mutableStateOf("Connect to the configured Instabox chess engine.")}
        var fenInput by remember{mutableStateOf("")}
        var showImport by remember{mutableStateOf(false)}
        var allowed by remember{mutableStateOf(false)}
        var promotion by remember{mutableStateOf(emptyList<String>())}
        var flipped by remember{mutableStateOf(false)}
        fun request(fen:String=origin,moves:List<String> = pos?.moves.orEmpty(),op:String="position",move:String=""){
            if(busy||!allowed)return
            if(getSystemService(KeyguardManager::class.java)?.isKeyguardLocked==true){status="Unlock your phone first.";return}
            val config=AiConfig.load(this@ChessPracticeActivity)
            if(!config.enabled||!config.valid()){status="Configure Instabox AI first.";return}
            busy=true;selected="";promotion=emptyList()
            status=if(op=="analyze")"Stockfish analyzing…" else "Checking legal position…"
            scope.launch{
                try{
                    val next=AiClient.chess(config,fen,moves,op,move)
                    origin=fen;pos=next;status=next.status
                }catch(e:CancellationException){throw e}
                catch(e:Exception){status="Chess request failed: ${e.message?.take(100) ?: "unavailable"}. Check server setup. Position unchanged."}
                finally{busy=false}
            }
        }
        val current=pos
        val board=ChessBoard.cells(current?.fen?:ChessBoard.START)
        val legal=current?.legal.orEmpty()
        val targets=ChessBoard.destinations(legal,selected.takeIf{it.isNotBlank()}?:"--")
        val glyphs=mapOf('p' to "♟",'n' to "♞",'b' to "♝",'r' to "♜",'q' to "♛",'k' to "♚")
        Scaffold(containerColor=Color(t.background),topBar={
            Row(Modifier.fillMaxWidth().padding(16.dp),verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){Text("HYDRA / CHESS",color=Color(t.accent),fontSize=11.sp);Text("Practice studio",style=MaterialTheme.typography.headlineSmall)}
                TextButton(onClick={finish()}){Text("Close")}
            }
        }){insets->
            Column(Modifier.fillMaxSize().padding(insets).verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                Text("Private analysis board",style=MaterialTheme.typography.titleLarge)
                Text("For your own practice or permitted analysis only, not live competitive games. Board positions and moves are sent to your configured Instabox server. No external game control.",style=MaterialTheme.typography.bodySmall)
                Row(verticalAlignment=Alignment.CenterVertically){
                    Checkbox(checked=allowed,onCheckedChange={if(!busy){allowed=it;selected="";promotion=emptyList()}})
                    Text("I am using this for permitted practice.")
                }
                if(busy)LinearProgressIndicator(modifier=Modifier.fillMaxWidth())
                Text(status,color=Color(t.accent))
                BoxWithConstraints(Modifier.fillMaxWidth()){
                    val size=maxWidth/8
                    Column{
                        for(row in 0..7){
                            Row{
                                for(col in 0..7){
                                    val visible=row*8+col
                                    val i=if(flipped)63-visible else visible
                                    val sq=ChessBoard.square(i);val p=board[i]
                                    val isTarget=sq in targets
                                    val highlight=sq==selected||isTarget||current?.suggestion?.let{it.startsWith(sq)||it.substringOrEmpty(2,4)==sq}==true
                                    val color=if(highlight)Color(t.accent).copy(alpha=.75f) else if((row+col)%2==0)Color(0xFFCBD6D8) else Color(0xFF526C76)
                                    val canClick=allowed&&!busy&&current!=null
                                    val name=if(p=='.')"empty" else "${if(p.isUpperCase())"White" else "Black"} ${when(p.lowercaseChar()){'p'->"pawn";'n'->"knight";'b'->"bishop";'r'->"rook";'q'->"queen";else->"king"}}"
                                    Box(Modifier.size(size).background(color).border(if(sq==selected)2.dp else 0.dp,Color(t.bright))
                                        .semantics{contentDescription="$sq, $name${if(isTarget)", legal destination" else ""}"}
                                        .clickable(enabled=canClick){
                                            if(sq==selected){selected=""}
                                            else if(selected.isNotBlank()&&sq in targets){
                                                val choices=legal.filter{it.startsWith(selected+sq)}
                                                if(choices.size==1)request(op="move",move=choices[0])else promotion=choices
                                            }else selected=if(legal.any{it.startsWith(sq)})sq else ""
                                        },contentAlignment=Alignment.Center){
                                        if(p!='.')Text(glyphs[p.lowercaseChar()].orEmpty(),fontSize=30.sp,color=if(p.isUpperCase())Color(0xFFFFF9EA) else Color(0xFF14212A),fontWeight=FontWeight.Bold)
                                        else if(isTarget)Box(Modifier.size(9.dp).background(Color(0xFF173D39),RoundedCornerShape(20.dp)))
                                        if(col==0)Text(sq.takeLast(1),modifier=Modifier.align(Alignment.TopStart).padding(2.dp),fontSize=9.sp,color=Color(0xFF14212A))
                                        if(row==7)Text(sq.take(1),modifier=Modifier.align(Alignment.BottomEnd).padding(2.dp),fontSize=9.sp,color=Color(0xFF14212A))
                                    }
                                }
                            }
                        }
                    }
                }
                Text(if(current==null)"Board not validated yet. Tap New game to load legal moves." else "${legal.size} legal moves · ${current.moves.size} played",style=MaterialTheme.typography.bodySmall)
                if(current?.lastSan?.isNotBlank()==true)Text("Last move: ${current.lastSan}")
                if(current?.suggestion?.isNotBlank()==true){
                    Card(Modifier.fillMaxWidth()){Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                        Text("Stockfish suggestion",style=MaterialTheme.typography.titleMedium)
                        Text("${current.suggestionSan} · ${current.suggestion}",color=Color(t.accent),fontSize=22.sp)
                        Text("Engine choice within a bounded search. Apply only to this practice board.",style=MaterialTheme.typography.bodySmall)
                        Button(enabled=allowed&&!busy,onClick={request(op="move",move=current.suggestion)},modifier=Modifier.fillMaxWidth()){Text("Apply suggested move")}
                    }}
                }
                Button(enabled=allowed&&!busy&&legal.isNotEmpty(),onClick={request(op="analyze")},modifier=Modifier.fillMaxWidth()){Text("Find best move")}
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    OutlinedButton(enabled=allowed&&!busy,onClick={request("startpos",emptyList())},modifier=Modifier.weight(1f)){Text("New game")}
                    OutlinedButton(enabled=allowed&&!busy&&current?.moves?.isNotEmpty()==true,onClick={request(moves=pos?.moves.orEmpty().dropLast(1))},modifier=Modifier.weight(1f)){Text("Undo")}
                    OutlinedButton(onClick={flipped=!flipped},modifier=Modifier.weight(1f)){Text("Flip")}
                }
                OutlinedButton(enabled=allowed&&!busy,onClick={showImport=true;fenInput=""},modifier=Modifier.fillMaxWidth()){Text("Import FEN position")}
                if(current!=null)Text("FEN: ${current.fen}",style=MaterialTheme.typography.bodySmall)
                Text("Move legality, checkmate and automatic draws are validated by python-chess. An imported FEN cannot reconstruct repetition history before import. No internet chess account or game is accessed.",style=MaterialTheme.typography.bodySmall)
            }
        }
        if(showImport)AlertDialog(onDismissRequest={showImport=false},title={Text("Import practice position")},text={
            OutlinedTextField(value=fenInput,onValueChange={fenInput=it.take(160)},label={Text("Six-field FEN")},modifier=Modifier.fillMaxWidth())
        },confirmButton={TextButton(enabled=fenInput.isNotBlank()&&!busy,onClick={showImport=false;request(fenInput.trim(),emptyList())}){Text("Validate and load")}},dismissButton={TextButton(onClick={showImport=false}){Text("Cancel")}})
        if(promotion.isNotEmpty())AlertDialog(onDismissRequest={promotion=emptyList()},title={Text("Promote pawn")},text={
            Column{promotion.forEach{move->TextButton(onClick={promotion=emptyList();request(op="move",move=move)}){Text(when(move.last()){'q'->"Queen";'r'->"Rook";'b'->"Bishop";else->"Knight"})}}}
        },confirmButton={TextButton(onClick={promotion=emptyList()}){Text("Cancel")}})
    }
}
private fun String.substringOrEmpty(start:Int,end:Int)=if(length>=end)substring(start,end)else ""
