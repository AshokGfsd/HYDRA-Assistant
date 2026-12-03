package com.hydra.assistant

import android.app.Activity
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Button
import android.widget.Toast
import android.view.Gravity
import kotlinx.coroutines.*

/** Explicit confirmation for a single bounded calculator action; no exported entry point. */
class ShizukuTouchActivity:Activity(){
    companion object{
        private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
        private var action:Job?=null
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        val key=ShizukuTouchPolicy.key(intent.getStringExtra("key").orEmpty())
        if(key==null||!ShizukuTouch.ready()){finish();return}
        val layout=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER;setPadding(32,32,32,32)}
        layout.addView(TextView(this).apply{text="Confirm calculator tap";textSize=25f})
        layout.addView(TextView(this).apply{text="Tap key $key once in the Calculator app that was already open. HYDRA will cancel if the app or key cannot be verified.";textSize=16f;setPadding(0,24,0,24)})
        layout.addView(Button(this).apply{text="Confirm single tap";setOnClickListener{
            if(action?.isActive==true){Toast.makeText(this@ShizukuTouchActivity,"A touch request is already running",Toast.LENGTH_SHORT).show();return@setOnClickListener}
            isEnabled=false
            val app=applicationContext
            finish()
            HydraSession.dismiss()
            action=scope.launch{
                delay(650)
                val result=ShizukuTouch.click(app,key)
                State.status(result)
                Toast.makeText(app,result,Toast.LENGTH_LONG).show()
            }
        }})
        layout.addView(Button(this).apply{text="Cancel";setOnClickListener{finish()}})
        setContentView(layout)
    }
}
