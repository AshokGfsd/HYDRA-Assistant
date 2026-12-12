package com.hydra.assistant

/** How much review an action needs before it runs. */
enum class Risk(val title:String){
    /** Reads state only. */
    READ("Read only"),
    /** Ordinary, easily undone device or navigation changes. */
    REVERSIBLE("Reversible"),
    /** Acts inside another app or prepares a message/call: shown and confirmed first. */
    SENSITIVE("Needs confirmation")
}
/** Where a step may sit in a plan. */
enum class Position{
    /** Anywhere. */
    ANY,
    /** Opens an app; only screen steps may follow it. */
    LAUNCH,
    /** Hands control to another app or to you; must be the last step. */
    LAST
}
enum class Args{NONE,TARGET,TARGET_AND_TEXT,TEXT,TARGET_OPTIONAL_TEXT}
/** Device capabilities a step needs at run time. */
enum class Capability(val title:String){
    SHIZUKU("Shizuku screen control"), CONTACTS("Contacts lookup"), CAMERA("Flashlight permission"),
    DEVICE_ADMIN("Screen lock admin"), MEDIA_SESSION("Active media player")
}

/** Everything HYDRA knows about one tool: arguments, risk, position, requirements, checks and retries. */
data class ActionSpec(
    val tool:String,
    val args:Args,
    val risk:Risk,
    val position:Position,
    val needs:Set<Capability> = emptySet(),
    /** How the result is confirmed, in plain words. */
    val verification:String,
    /** Extra attempts after a failure. Only read-only steps are retried automatically. */
    val retries:Int=0,
    val label:(AgentStep)->String
)

object ActionRegistry {
    const val MAX_STEPS=6
    private val specs=listOf(
        ActionSpec("volume_up",Args.NONE,Risk.REVERSIBLE,Position.ANY,verification="Reads the media volume before and after."){"Increase media volume"},
        ActionSpec("volume_down",Args.NONE,Risk.REVERSIBLE,Position.ANY,verification="Reads the media volume before and after."){"Decrease media volume"},
        ActionSpec("torch_on",Args.NONE,Risk.REVERSIBLE,Position.ANY,setOf(Capability.CAMERA),"Android torch callback."){"Turn on the flashlight"},
        ActionSpec("torch_off",Args.NONE,Risk.REVERSIBLE,Position.ANY,setOf(Capability.CAMERA),"Android torch callback."){"Turn off the flashlight"},
        ActionSpec("battery",Args.NONE,Risk.READ,Position.ANY,verification="Battery service reading.",retries=1){"Read battery"},
        ActionSpec("time",Args.NONE,Risk.READ,Position.ANY,verification="System clock.",retries=1){"Read time"},
        ActionSpec("date",Args.NONE,Risk.READ,Position.ANY,verification="System clock.",retries=1){"Read date"},
        ActionSpec("open_app",Args.TARGET,Risk.REVERSIBLE,Position.LAUNCH,verification="With Shizuku: the app comes to the front. Otherwise dispatched only."){"Open ${it.target}"},
        ActionSpec("youtube_search",Args.TARGET,Risk.REVERSIBLE,Position.LAUNCH,verification="With Shizuku: YouTube comes to the front. Otherwise you pick the result."){"Search YouTube for ${it.target}"},
        ActionSpec("web_search",Args.TARGET,Risk.REVERSIBLE,Position.LAST,verification="Dispatched; page not checked."){"Search the web for ${it.target}"},
        ActionSpec("sms_draft",Args.TARGET_AND_TEXT,Risk.SENSITIVE,Position.LAST,setOf(Capability.CONTACTS),"Opens a draft; you check and send it."){"Draft SMS to ${it.target}: ${it.text}"},
        ActionSpec("whatsapp_draft",Args.TARGET_AND_TEXT,Risk.SENSITIVE,Position.LAST,setOf(Capability.CONTACTS),"Opens a draft; you check and send it."){"Draft WhatsApp message to ${it.target}: ${it.text} (send manually)"},
        ActionSpec("dial",Args.TARGET,Risk.SENSITIVE,Position.LAST,setOf(Capability.CONTACTS),"Opens the dialer; you place the call."){"Open dialer for ${it.target}"},
        ActionSpec("media_next",Args.NONE,Risk.REVERSIBLE,Position.LAST,setOf(Capability.MEDIA_SESSION),"Media session state where available."){"Next track"},
        ActionSpec("media_previous",Args.NONE,Risk.REVERSIBLE,Position.LAST,setOf(Capability.MEDIA_SESSION),"Media session state where available."){"Previous track"},
        ActionSpec("media_pause",Args.NONE,Risk.REVERSIBLE,Position.LAST,setOf(Capability.MEDIA_SESSION),"Media session state where available."){"Pause media"},
        ActionSpec("media_resume",Args.NONE,Risk.REVERSIBLE,Position.LAST,setOf(Capability.MEDIA_SESSION),"Media session state where available."){"Resume media"},
        ActionSpec("internet_settings",Args.NONE,Risk.REVERSIBLE,Position.LAST,verification="Opens settings; you change the switch."){"Open Internet settings for manual change"},
        ActionSpec("hotspot_settings",Args.NONE,Risk.REVERSIBLE,Position.LAST,verification="Opens settings; you change the switch."){"Open hotspot settings for manual change"},
        ActionSpec("lock",Args.NONE,Risk.REVERSIBLE,Position.LAST,setOf(Capability.DEVICE_ADMIN),"Keyguard reports locked."){"Lock phone"},
        ActionSpec("app_search",Args.TARGET_AND_TEXT,Risk.REVERSIBLE,Position.LAST,verification="Dispatched to the app's search."){"Search ${it.target} for ${it.text}"},
        ActionSpec("map_search",Args.TARGET,Risk.REVERSIBLE,Position.LAST,verification="Dispatched to a maps app."){"Find ${it.target} on a map"},
        ActionSpec("app_settings",Args.TARGET,Risk.REVERSIBLE,Position.LAST,verification="Opens app settings; changes are manual."){"Open settings for ${it.target} (manual changes)"},
        ActionSpec("share_draft",Args.TEXT,Risk.SENSITIVE,Position.LAST,verification="Opens the share sheet; you choose and send."){"Share draft: ${it.text} (choose destination manually)"},
        ActionSpec("calendar_draft",Args.TARGET,Risk.SENSITIVE,Position.LAST,verification="Opens a calendar draft; you save it."){"Calendar draft: ${it.target} (set date/time and save manually)"},
        // Screen control through Shizuku: observe, act, observe again.
        ActionSpec("screen_tap",Args.TARGET,Risk.SENSITIVE,Position.ANY,setOf(Capability.SHIZUKU),"Screen re-read; the tap counts only if the screen changed."){"Tap “${it.target}” on screen"},
        ActionSpec("screen_scroll",Args.TARGET_OPTIONAL_TEXT,Risk.SENSITIVE,Position.ANY,setOf(Capability.SHIZUKU),"Screen re-read after each swipe; stops at the end of the list."){if(it.text.isBlank())"Scroll ${it.target}" else "Scroll ${it.target} until “${it.text}” is visible"},
        ActionSpec("screen_type",Args.TARGET_OPTIONAL_TEXT,Risk.SENSITIVE,Position.ANY,setOf(Capability.SHIZUKU),"Field re-read; must contain the typed text. Search fields are submitted, other fields never."){"Type “${it.text}”${if(it.target.isBlank())"" else " into ${it.target}"}"},
        ActionSpec("screen_back",Args.NONE,Risk.REVERSIBLE,Position.ANY,setOf(Capability.SHIZUKU),"Screen re-read; must change."){"Go back"},
        ActionSpec("screen_home",Args.NONE,Risk.REVERSIBLE,Position.LAST,setOf(Capability.SHIZUKU),"Launcher comes to the front."){"Go to the home screen"},
        ActionSpec("play_result",Args.TARGET,Risk.SENSITIVE,Position.ANY,setOf(Capability.SHIZUKU),"Picks the best-matching visible result, asks if unclear, then checks for player controls."){"Play the best match for “${it.target}”"}
    ).associateBy{it.tool}

    val tools:Set<String> get()=specs.keys
    val screenTools=setOf("screen_tap","screen_scroll","screen_type","screen_back","screen_home","play_result")
    fun spec(tool:String)=specs[tool]
    /** Short display name for reports, e.g. "YouTube search". */
    fun title(tool:String)=tool.replace('_',' ').replaceFirstChar{it.uppercase()}.replace("Youtube","YouTube").replace("Sms","SMS").replace("Whatsapp","WhatsApp")
    fun label(step:AgentStep)=specs[step.tool]?.label?.invoke(step)?:"Unsupported action"
    /** Plans made only of read-only or reversible steps run straight away; anything else is reviewed first. */
    fun needsReview(steps:List<AgentStep>)=steps.any{(specs[it.tool]?.risk?:Risk.SENSITIVE)==Risk.SENSITIVE}
    fun needs(steps:List<AgentStep>)=steps.flatMap{specs[it.tool]?.needs.orEmpty()}.toSet()
}
