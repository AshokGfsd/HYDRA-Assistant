package com.hydra.assistant

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** Explicit confirmation for one bounded touch request; not exported. Runs in its own task so Calculator returns after it. */
class ShizukuTouchActivity:Activity(){
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        val plan=ShizukuTouchPolicy.fromExtras(intent.getStringExtra("app"),intent.getStringArrayExtra("keys"),intent.getStringExtra("label"))
        if(plan==null||!ShizukuTouch.ready()||ShizukuTouch.running()){finish();return}
        val text=ShizukuTouchPolicy.confirmation(plan)
        val layout=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER;setPadding(48,48,48,48)}
        layout.addView(TextView(this).apply{this.text=text.title;textSize=22f})
        layout.addView(TextView(this).apply{this.text=text.body;textSize=16f;setPadding(0,24,0,24)})
        layout.addView(Button(this).apply{this.text=text.button;setOnClickListener{
            isEnabled=false
            val app=applicationContext
            finish()
            HydraSession.dismiss()
            ShizukuTouch.start(app,plan)
        }})
        layout.addView(Button(this).apply{this.text="Cancel";setOnClickListener{finish()}})
        setContentView(layout)
    }
}
