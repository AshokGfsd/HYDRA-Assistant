package com.hydra.assistant

import android.app.AlertDialog
import android.app.KeyguardManager
import android.graphics.Bitmap
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.*
import android.content.Intent
import androidx.activity.ComponentActivity
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The only place that may send a screenshot: explicit review, then per-image approval. */
class VisionReviewActivity:ComponentActivity(){
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var analysis:Job?=null
    private lateinit var result:TextView
    private lateinit var preview:ImageView
    private lateinit var ocr:Button
    private lateinit var remote:Button
    private lateinit var question:EditText
    private lateinit var status:TextView
    private var seen:VisionSnapshot?=null
    private var generation=0
    private fun dp(n:Int)=(n*resources.displayMetrics.density+.5f).toInt()
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if(getSystemService(KeyguardManager::class.java)?.isKeyguardLocked==true){VisionStore.clear();finish();return}
        StudioAppearance.initialize(this)
        val t=StudioAppearance.flow.value.theme
        val scroll=ScrollView(this)
        val col=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(18),dp(20),dp(28));setBackgroundColor(t.background)}
        scroll.addView(col);setContentView(scroll)
        fun label(text:String,sp:Float=14f)=TextView(this).apply{this.text=text;textSize=sp;setTextColor(t.ink);setPadding(0,dp(6),0,dp(8))}
        fun add(v:View){col.addView(v,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(8)})}
        fun button(text:String,action:()->Unit)=Button(this).apply{this.text=text;isAllCaps=false;setOnClickListener{action()}}
        add(label("HYDRA / VISION",12f))
        add(label("Screen review",28f))
        add(label("One capture, held only in memory for up to two minutes. Avoid passwords, messages, account details or other private content."))
        status=label(VisionStore.status.value);add(status)
        preview=ImageView(this).apply{adjustViewBounds=true;scaleType=ImageView.ScaleType.FIT_CENTER;maxHeight=dp(390);contentDescription="Captured screen preview"}
        add(preview)
        question=EditText(this).apply{hint="What is on this screen?";setTextColor(t.ink);setHintTextColor(t.muted);setSingleLine(false);maxLines=3;filters=arrayOf(android.text.InputFilter.LengthFilter(500))}
        add(question)
        ocr=button("Read text locally"){readLocal()}.apply{isEnabled=false};add(ocr)
        remote=button("Analyze image with Instabox"){approveUpload()}.apply{isEnabled=false};add(remote)
        add(button("Discard capture"){VisionStore.clear();finish()})
        add(button("Close review"){finish()})
        result=label("",16f);add(result)
        scope.launch{VisionStore.snapshot.collectLatest{snapshot->
            if(snapshot!==seen){
                generation++;analysis?.cancel();analysis=null;seen=snapshot
                result.text=""
                preview.setImageBitmap(snapshot?.bitmap)
                ocr.isEnabled=snapshot!=null;remote.isEnabled=snapshot!=null
                status.text=if(snapshot==null)"No active capture. Use Agent → Capture screen." else "Preview ready. Nothing uploaded."
            }
        }}
    }
    private fun usable():VisionSnapshot?=VisionStore.current()?.takeIf{it===seen&&getSystemService(KeyguardManager::class.java)?.isKeyguardLocked!=true}
    private fun readLocal(){
        val shot=usable()?:return
        if(analysis?.isActive==true)return
        val ticket=++generation
        ocr.isEnabled=false;remote.isEnabled=false;status.text="Reading Latin-script text on device…"
        val client=TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try{
            client.process(InputImage.fromBitmap(shot.bitmap,0))
                .addOnSuccessListener{data->
                    if(generation==ticket&&usable()===shot){
                        result.text=data.text.take(6000).ifBlank{"No readable Latin-script text found."}
                        status.text="Local OCR complete. Tamil script is not supported by this OCR engine."
                    }
                }.addOnFailureListener{
                    if(generation==ticket&&usable()===shot)status.text="Local OCR failed."
                }.addOnCompleteListener{
                    client.close()
                    if(generation==ticket&&usable()===shot){ocr.isEnabled=true;remote.isEnabled=true}
                }
        }catch(_:Exception){client.close();status.text="Local OCR unavailable.";ocr.isEnabled=true;remote.isEnabled=true}
    }
    private fun approveUpload(){
        val shot=usable()?:return
        val config=AiConfig.load(this)
        if(!config.enabled||!config.valid()){status.text="Enable your HTTPS Instabox AI configuration first.";return}
        val ask=question.text.toString().trim().ifBlank{"Describe the visible screen and identify readable labels."}
        AlertDialog.Builder(this).setTitle("Send this image to your server?")
            .setMessage("Only the previewed screenshot and your question will be sent to ${java.net.URI(config.url).host}. Check that no private information is visible. Analysis is read-only.")
            .setNegativeButton("Cancel",null).setPositiveButton("Send image"){_,_->
                if(usable()===shot)analyze(shot,config,ask)
            }.show()
    }
    private fun analyze(shot:VisionSnapshot,config:AiConfig,ask:String){
        if(analysis?.isActive==true)return
        val ticket=++generation
        ocr.isEnabled=false;remote.isEnabled=false;status.text="Analyzing image with your server…";result.text=""
        analysis=scope.launch{
            try{
                val bytes=withContext(Dispatchers.Default){
                    val b=shot.bitmap;val factor=min(1f,1280f/max(b.width,b.height))
                    val scaled=Bitmap.createScaledBitmap(b,(b.width*factor).roundToInt().coerceAtLeast(1),(b.height*factor).roundToInt().coerceAtLeast(1),true)
                    try{ByteArrayOutputStream().use{out->check(scaled.compress(Bitmap.CompressFormat.JPEG,83,out));out.toByteArray()}}
                    finally{if(scaled!==b)scaled.recycle()}
                }
                if(usable()!==shot)return@launch
                val answer=AiClient.vision(config,bytes,ask)
                if(generation==ticket&&usable()===shot){result.text=answer;status.text="AI analysis · Verify important details yourself."}
            }catch(e:CancellationException){throw e}catch(e:Exception){
                if(generation==ticket&&usable()===shot)status.text="Vision unavailable: ${e.message?.take(110) ?: "request failed"}. Check server vision setup."
            }finally{if(generation==ticket&&usable()===shot){ocr.isEnabled=true;remote.isEnabled=true}}
        }
    }
    override fun onStop(){
        super.onStop()
        generation++;analysis?.cancel()
        VisionStore.clear("Review closed; capture discarded.")
        if(::preview.isInitialized)preview.setImageDrawable(null)
        if(::result.isInitialized)result.text=""
        seen=null
    }
    override fun onDestroy(){scope.cancel();super.onDestroy()}
}
