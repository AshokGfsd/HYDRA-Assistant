package com.hydra.assistant

import android.app.Activity
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class VisionSnapshot(val bitmap:Bitmap,val expiresAt:Long)

/** One in-memory screenshot, never a file. Call only on the main thread. */
object VisionStore{
    private val main=Handler(Looper.getMainLooper())
    val snapshot=MutableStateFlow<VisionSnapshot?>(null)
    val status=MutableStateFlow("No screen captured.")
    private val expire=Runnable{clear("Capture expired. Capture again.")}
    fun clear(message:String="Capture cleared."){
        main.removeCallbacks(expire)
        snapshot.value=null
        status.value=message
    }
    fun publish(bitmap:Bitmap){
        clear()
        snapshot.value=VisionSnapshot(bitmap,SystemClock.elapsedRealtime()+120000)
        status.value="Screen ready. Open Vision review."
        main.postDelayed(expire,120000)
    }
    fun current():VisionSnapshot?=snapshot.value?.takeIf{SystemClock.elapsedRealtime()<it.expiresAt}
}

object VisionCapture{
    fun request(ctx:Context):String{
        if(ctx.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked==true)return "Unlock your phone first."
        val intent=Intent(ctx,VisionConsentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val launched=if(ctx is Activity)runCatching{ctx.startActivity(intent)}.isSuccess else HydraAssistantService.launchInstalled(ctx,intent)
        return if(launched)"Approve Android screen sharing. One screen will be captured after a short countdown." else "Open HYDRA Agent, then tap Capture screen."
    }
}

/** A fresh Android permission grant is required for each capture. Never exported. */
class VisionConsentActivity:ComponentActivity(){
    private val grant=registerForActivityResult(ActivityResultContracts.StartActivityForResult()){result->
        val data=result.data
        if(result.resultCode==Activity.RESULT_OK&&data!=null){
            val service=Intent(this,VisionCaptureService::class.java).putExtra("result",result.resultCode).putExtra("grant",data)
            runCatching{ContextCompat.startForegroundService(this,service)}.onFailure{
                VisionStore.status.value="Screen capture could not start."
            }
        }else VisionStore.status.value="Screen sharing cancelled."
        finish()
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if(savedInstanceState!=null)return
        if(getSystemService(KeyguardManager::class.java)?.isKeyguardLocked==true){finish();return}
        VisionStore.clear("Waiting for Android screen-sharing consent.")
        stopService(Intent(this,VisionCaptureService::class.java))
        // Stop recognition to avoid accidentally transcribing the review or running commands.
        VoiceService.stopAll(this)
        val manager=getSystemService(MediaProjectionManager::class.java)
        if(manager==null){VisionStore.status.value="Screen sharing unavailable.";finish();return}
        runCatching{grant.launch(manager.createScreenCaptureIntent())}.onFailure{
            VisionStore.status.value="Android could not open screen-sharing consent.";finish()
        }
    }
}

/** Foreground-only, bounded single-frame capture. No microphone, storage, or network. */
class VisionCaptureService:Service(){
    private val main=Handler(Looper.getMainLooper())
    private var projection:MediaProjection?=null
    private var display:VirtualDisplay?=null
    private var reader:ImageReader?=null
    private var running=false
    private var density=160
    private var notBefore=0L
    private val timeout=Runnable{finishCapture("No usable frame received. Try again from the target screen.")}
    private val callback=object:MediaProjection.Callback(){
        override fun onStop(){if(running)finishCapture("Screen sharing stopped.")}
        override fun onCapturedContentResize(width:Int,height:Int){
            if(running&&display!=null&&width>0&&height>0)runCatching{
                val (w,h)=size(width,height)
                if(reader?.width!=w||reader?.height!=h){
                    val old=reader
                    val fresh=makeReader(w,h)
                    display?.resize(w,h,density)
                    display?.surface=fresh.surface
                    reader=fresh
                    old?.close()
                    notBefore=max(notBefore,SystemClock.elapsedRealtime()+450)
                }
            }.onFailure{finishCapture("Screen size changed. Capture again.")}
        }
    }
    override fun onBind(intent:Intent?):IBinder?=null
    private fun size(w:Int,h:Int):Pair<Int,Int>{
        val scale=min(1f,1920f/max(w,h).coerceAtLeast(1))
        return (w*scale).roundToInt().coerceAtLeast(2) to (h*scale).roundToInt().coerceAtLeast(2)
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        if(intent?.action=="STOP"){finishCapture("Capture cancelled.");return START_NOT_STICKY}
        if(running)return START_NOT_STICKY
        @Suppress("DEPRECATION")
        val grant=if(Build.VERSION.SDK_INT>=33)intent?.getParcelableExtra("grant",Intent::class.java)else intent?.getParcelableExtra<Intent>("grant")
        if(grant==null||intent?.getIntExtra("result",Activity.RESULT_CANCELED)!=Activity.RESULT_OK){stopSelf();return START_NOT_STICKY}
        try{
            val nm=requireNotNull(getSystemService(NotificationManager::class.java))
            nm.createNotificationChannel(NotificationChannel("hydra_capture","HYDRA screen capture",NotificationManager.IMPORTANCE_LOW))
            nm.createNotificationChannel(NotificationChannel("hydra_vision","HYDRA vision review",NotificationManager.IMPORTANCE_DEFAULT))
            val stop=PendingIntent.getService(this,91,Intent(this,VisionCaptureService::class.java).setAction("STOP"),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val notice=NotificationCompat.Builder(this,"hydra_capture").setSmallIcon(android.R.drawable.ic_menu_camera)
                .setContentTitle("HYDRA · Capturing one screen").setContentText("Return to your target screen now. Capture in 3 seconds.").setOngoing(true)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel,"Cancel",stop).build()
            startForeground(91,notice,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            running=true
            val manager=requireNotNull(getSystemService(MediaProjectionManager::class.java))
            val p=manager.getMediaProjection(Activity.RESULT_OK,grant)?:error("No projection")
            projection=p;p.registerCallback(callback,main)
            val metrics=resources.displayMetrics
            density=metrics.densityDpi
            val wm=requireNotNull(getSystemService(WindowManager::class.java))
            val bounds=wm.maximumWindowMetrics.bounds
            val (w,h)=size(bounds.width(),bounds.height())
            notBefore=SystemClock.elapsedRealtime()+3000
            val r=makeReader(w,h);reader=r
            display=p.createVirtualDisplay("HYDRA one shot",w,h,density,DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,r.surface,null,main)
            if(display==null)error("No display")
            VisionStore.status.value="Capturing one frame in 3 seconds."
            main.postDelayed(timeout,12000)
        }catch(e:Exception){finishCapture("Screen capture unavailable: "+e.javaClass.simpleName)}
        return START_NOT_STICKY
    }
    private fun makeReader(w:Int,h:Int):ImageReader=ImageReader.newInstance(w,h,PixelFormat.RGBA_8888,2).apply{
        setOnImageAvailableListener({source->
            val image=runCatching{source.acquireLatestImage()}.getOrNull()?:return@setOnImageAvailableListener
            image.use{
                if(!running||source!==reader||SystemClock.elapsedRealtime()<notBefore)return@use
                if(getSystemService(KeyguardManager::class.java)?.isKeyguardLocked==true){finishCapture("Phone locked; capture discarded.");return@use}
                val bitmap=runCatching{copyFrame(it)}.getOrNull()?:return@use
                if(isBlank(bitmap)){bitmap.recycle();return@use}
                // Close the acquired image before releasing its reader.
                running=false
                VisionStore.publish(bitmap)
                main.post{finishCapture(null);showReviewNotification()}
            }
        },main)
    }
    private fun copyFrame(image:Image):Bitmap{
        val plane=image.planes[0]
        require(plane.pixelStride==4)
        val w=image.width;val h=image.height
        val padded=plane.rowStride/4
        require(padded>=w&&padded<=w+512)
        // Some devices omit padding on the last row.
        val src=plane.buffer.duplicate()
        val raw=java.nio.ByteBuffer.allocate(padded*h*4)
        src.rewind();raw.put(src);raw.rewind()
        val wide=Bitmap.createBitmap(padded,h,Bitmap.Config.ARGB_8888)
        wide.copyPixelsFromBuffer(raw)
        if(padded==w)return wide
        val cropped=Bitmap.createBitmap(wide,0,0,w,h);wide.recycle();return cropped
    }
    private fun isBlank(b:Bitmap):Boolean{
        var light=0
        for(y in 1..8)for(x in 1..8){
            val p=b.getPixel(x*(b.width-1)/9,y*(b.height-1)/9)
            if(Color.red(p)+Color.green(p)+Color.blue(p)>36)light++
        }
        return light<2
    }
    private fun showReviewNotification(){
        val open=PendingIntent.getActivity(this,92,Intent(this,VisionReviewActivity::class.java),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n=NotificationCompat.Builder(this,"hydra_vision").setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("HYDRA · Screen ready").setContentText("Tap to review the private capture. Expires in 2 minutes.")
            .setContentIntent(open).setAutoCancel(true).setTimeoutAfter(120000).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build()
        runCatching{getSystemService(NotificationManager::class.java)?.notify(92,n)}
    }
    private fun finishCapture(message:String?){
        running=false;main.removeCallbacks(timeout)
        if(message!=null)VisionStore.status.value=message
        display?.release();display=null
        reader?.close();reader=null
        projection?.let{p->runCatching{p.unregisterCallback(callback)};runCatching{p.stop()}};projection=null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }
    override fun onDestroy(){if(running)finishCapture("Capture stopped.");super.onDestroy()}
}
