package com.hydra.assistant

import android.app.KeyguardManager
import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import android.provider.Settings
import android.content.pm.PackageManager

/** Only supported Android intents. Never sends arbitrary URLs, coordinates, or shell commands. */
object AppInteraction{
    private data class Route(val intent:Intent?=null,val error:String?=null)
    private fun route(ctx:Context,s:AgentStep):Route{
        InteractionPolicy.validate(s)?.let{return Route(error=it)}
        if(ctx.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked==true)return Route(error="Unlock the phone first.")
        val intent=when(s.tool){
            "app_search","app_settings"->{
                val app=AppLauncher.resolve(ctx,s.target)
                val pkg=app.intent?.component?.packageName ?: app.intent?.`package`
                if(pkg.isNullOrBlank())return Route(error=app.error?:"Cannot resolve the installed application.")
                if(s.tool=="app_settings")Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.fromParts("package",pkg,null))
                else Intent(Intent.ACTION_SEARCH).setPackage(pkg).putExtra(SearchManager.QUERY,s.text)
            }
            "map_search"->Intent(Intent.ACTION_VIEW,Uri.parse("geo:0,0?q="+Uri.encode(s.target)))
            "share_draft"->Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,s.text)
            "calendar_draft"->Intent(Intent.ACTION_INSERT,CalendarContract.Events.CONTENT_URI).putExtra(CalendarContract.Events.TITLE,s.target)
            else->return Route(error="Unsupported interaction.")
        }
        val handlers=ctx.packageManager.queryIntentActivities(intent,PackageManager.MATCH_DEFAULT_ONLY)
            .filter{it.activityInfo.exported&&it.activityInfo.enabled&&it.activityInfo.applicationInfo.enabled}
        if(handlers.isEmpty())return Route(error=if(s.tool=="app_search")"This app does not expose an Android search interface. Open it and search manually." else "No compatible application handles this request.")
        val launch=if(s.tool=="share_draft")Intent.createChooser(intent,"Share text — choose destination") else intent
        return Route(launch)
    }
    fun preflight(ctx:Context,s:AgentStep):String?=try{route(ctx,s).error}catch(e:Exception){"Android interaction unavailable: ${e.javaClass.simpleName}"}
    fun run(ctx:Context,s:AgentStep):ToolResult{
        val r=route(ctx,s)
        val intent=r.intent?:return ToolResult(Outcome.FAILED,r.error?:"No supported target.")
        if(!HydraAssistantService.launchInstalled(ctx,intent))return ToolResult(Outcome.FAILED,"Android did not accept the interaction.")
        return when(s.tool){
            "app_search"->ToolResult(Outcome.DISPATCHED,"App search requested. Results are not independently verified.")
            "map_search"->ToolResult(Outcome.DISPATCHED,"Map search requested. Check the selected location.")
            "app_settings"->ToolResult(Outcome.MANUAL,"App settings requested. Make any changes yourself.")
            "share_draft"->ToolResult(Outcome.MANUAL,"Share chooser opened by request. Choose the destination and confirm manually.")
            "calendar_draft"->ToolResult(Outcome.MANUAL,"Calendar event draft requested. Set date and time, then save yourself.")
            else->ToolResult(Outcome.UNKNOWN,"Interaction dispatched; check the phone.")
        }
    }
}
