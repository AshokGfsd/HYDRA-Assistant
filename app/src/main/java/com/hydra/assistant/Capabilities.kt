package com.hydra.assistant

/** Facts about what this phone currently allows HYDRA to do. Collected by the app; never sent anywhere. */
data class DeviceSnapshot(
    val microphone:Boolean=false,
    val defaultAssistant:Boolean=false,
    val aiConfigured:Boolean=false,
    val contacts:Boolean=false,
    val camera:Boolean=false,
    val screenLockAdmin:Boolean=false,
    val shizuku:String="Shizuku not running",
    val screenInspection:Boolean=false,
    val voiceOutput:Boolean=true
)
data class CapabilityRow(
    val id:String,val title:String,val detail:String,val ready:Boolean,
    /** Essential rows are needed for HYDRA to work at all; the rest unlock extra actions. */
    val essential:Boolean,
    /** Button text when not ready; null when nothing can be done from HYDRA. */
    val action:String?
)

/** Central list of permissions and capabilities, with what each one unlocks. */
object Capabilities {
    const val SHIZUKU_READY="Connected · ADB shell authorized"
    fun rows(s:DeviceSnapshot):List<CapabilityRow> = listOf(
        CapabilityRow("mic","Microphone",if(s.microphone)"Wake word and voice commands" else "Needed to hear “Hey Hydra” and your commands",s.microphone,true,"Allow"),
        CapabilityRow("assistant","Default assistant",if(s.defaultAssistant)"Opens over any app" else "Lets HYDRA open over other apps and read the screen you ask about",s.defaultAssistant,true,"Set up"),
        CapabilityRow("ai","Instabox AI",if(s.aiConfigured)"Understanding, planning and conversation" else "Needed for natural requests and multi-step plans",s.aiConfigured,true,"Configure"),
        CapabilityRow("shizuku","Screen control",if(s.shizuku==SHIZUKU_READY)"Tap, scroll and type inside apps, checked after every step" else "${s.shizuku}. Needed to act inside apps",s.shizuku==SHIZUKU_READY,false,"Authorize"),
        CapabilityRow("screen","Screen text reading",if(s.screenInspection)"Reads the screen only when you ask" else "Lets HYDRA describe what is on screen",s.screenInspection,false,"Turn on"),
        CapabilityRow("contacts","Contacts",if(s.contacts)"Names resolved on the phone, never uploaded" else "Needed to message or call people by name",s.contacts,false,"Allow"),
        CapabilityRow("camera","Flashlight",if(s.camera)"Torch on and off" else "Needed to switch the flashlight",s.camera,false,"Allow"),
        CapabilityRow("admin","Screen lock",if(s.screenLockAdmin)"Can lock the screen on request" else "Needed to lock the phone by voice",s.screenLockAdmin,false,"Enable"),
        CapabilityRow("voice","Spoken replies",if(s.voiceOutput)"HYDRA answers out loud" else "Replies are shown, not spoken",s.voiceOutput,false,"Turn on")
    )
    fun summary(rows:List<CapabilityRow>):String{
        val missing=rows.filter{it.essential&&!it.ready}
        return if(missing.isEmpty())"${rows.count{it.ready}} of ${rows.size} capabilities ready" else "Setup needed: ${missing.joinToString(", "){it.title.lowercase()}}"
    }
}
