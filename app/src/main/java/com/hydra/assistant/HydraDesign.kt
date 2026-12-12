package com.hydra.assistant

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Design tokens. Every colour comes from the chosen HYDRA theme, so the app and overlay stay one identity. */
@Immutable data class HydraColors(
    val background:Color,val surface:Color,val raised:Color,val line:Color,val ink:Color,val muted:Color,
    val accent:Color,val bright:Color,val deep:Color,val core:Color,
    val success:Color=Color(0xFF7BE0A6),val warning:Color=Color(0xFFFFC46B),val danger:Color=Color(0xFFFF7A8A)
){
    fun tone(t:Tone)=when(t){Tone.IDLE->muted;Tone.ACTIVE->accent;Tone.ATTENTION->warning;Tone.SUCCESS->success;Tone.ERROR->danger}
}
fun hydraColors(p:StudioPreferences):HydraColors{
    val t=p.theme
    return HydraColors(
        background=Color(t.background),surface=Color(mixColor(t.surface,t.background,.42f)),raised=Color(t.surface),
        line=Color(t.ink).copy(alpha=.10f),ink=Color(t.ink),muted=Color(t.muted),accent=Color(t.accent),bright=Color(t.bright),
        deep=Color(t.deep),core=Color(0xFF000000.toInt() or p.coreColor.rgb)
    )
}
val LocalHydra=staticCompositionLocalOf{hydraColors(StudioPreferences())}
object Space{val xs=4.dp;val s=8.dp;val m=12.dp;val l=16.dp;val xl=24.dp;val xxl=32.dp}
private val Mono=FontFamily.Monospace
private fun hydraType()=Typography(
    displaySmall=TextStyle(fontSize=34.sp,lineHeight=40.sp,fontWeight=FontWeight.Light,letterSpacing=(-0.6).sp),
    headlineSmall=TextStyle(fontSize=24.sp,lineHeight=30.sp,fontWeight=FontWeight.Normal,letterSpacing=(-0.3).sp),
    titleLarge=TextStyle(fontSize=19.sp,lineHeight=25.sp,fontWeight=FontWeight.Medium),
    titleMedium=TextStyle(fontSize=16.sp,lineHeight=22.sp,fontWeight=FontWeight.SemiBold),
    bodyLarge=TextStyle(fontSize=15.sp,lineHeight=22.sp),
    bodyMedium=TextStyle(fontSize=14.sp,lineHeight=20.sp),
    bodySmall=TextStyle(fontSize=12.5.sp,lineHeight=18.sp),
    labelLarge=TextStyle(fontSize=14.sp,lineHeight=18.sp,fontWeight=FontWeight.SemiBold,letterSpacing=0.2.sp),
    labelSmall=TextStyle(fontSize=10.5.sp,lineHeight=14.sp,fontWeight=FontWeight.Medium,letterSpacing=1.8.sp,fontFamily=Mono)
)

@Composable fun HydraTheme(appearance:StudioPreferences,content:@Composable ()->Unit){
    val c=hydraColors(appearance)
    CompositionLocalProvider(LocalHydra provides c){
        MaterialTheme(
            colorScheme=darkColorScheme(primary=c.accent,onPrimary=c.background,secondary=c.bright,background=c.background,onBackground=c.ink,
                surface=c.surface,onSurface=c.ink,surfaceVariant=c.raised,onSurfaceVariant=c.muted,outline=c.line,outlineVariant=c.line,
                primaryContainer=c.deep,onPrimaryContainer=c.bright,error=c.danger,onError=c.background,surfaceContainer=c.surface,surfaceContainerHigh=c.raised),
            typography=hydraType(),
            shapes=Shapes(small=RoundedCornerShape(10.dp),medium=RoundedCornerShape(14.dp),large=RoundedCornerShape(20.dp),extraLarge=RoundedCornerShape(28.dp)),
            content=content
        )
    }
}

/** Uppercase telemetry label: the HUD voice of the interface. */
@Composable fun Overline(text:String,modifier:Modifier=Modifier,color:Color=LocalHydra.current.muted)=
    Text(text.uppercase(),modifier=modifier,style=MaterialTheme.typography.labelSmall,color=color)

@Composable fun ScreenHeader(overline:String,title:String,subtitle:String?=null){
    Column(Modifier.padding(top=Space.s,bottom=Space.xs),verticalArrangement=Arrangement.spacedBy(6.dp)){
        Overline(overline,color=LocalHydra.current.accent)
        Text(title,style=MaterialTheme.typography.displaySmall)
        if(subtitle!=null)Text(subtitle,style=MaterialTheme.typography.bodyMedium,color=LocalHydra.current.muted)
    }
}

/** The single container used across the app: hairline border, quiet surface, generous padding. */
@Composable fun Panel(modifier:Modifier=Modifier,title:String?=null,overline:String?=null,onClick:(()->Unit)?=null,highlight:Color?=null,content:@Composable ColumnScope.()->Unit){
    val c=LocalHydra.current
    val shape=RoundedCornerShape(20.dp)
    Surface(
        modifier=modifier.fillMaxWidth().then(if(onClick!=null)Modifier.clickable(onClick=onClick) else Modifier),
        shape=shape,color=c.surface,border=BorderStroke(1.dp,highlight?.copy(alpha=.45f)?:c.line)
    ){
        Column(Modifier.background(Brush.verticalGradient(listOf(c.raised.copy(alpha=.28f),Color.Transparent))).padding(18.dp),verticalArrangement=Arrangement.spacedBy(Space.m)){
            if(overline!=null)Overline(overline)
            if(title!=null)Text(title,style=MaterialTheme.typography.titleLarge)
            content()
        }
    }
}

@Composable fun StatusDot(tone:Tone,size:Int=8){
    Box(Modifier.size(size.dp).background(LocalHydra.current.tone(tone),CircleShape))
}
@Composable fun StatusPill(status:TaskStatus,modifier:Modifier=Modifier){
    val c=LocalHydra.current
    Row(modifier.border(1.dp,c.tone(status.tone).copy(alpha=.35f),CircleShape).background(c.tone(status.tone).copy(alpha=.08f),CircleShape)
        .padding(horizontal=12.dp,vertical=6.dp).semantics{contentDescription="Status: ${status.label}"},
        verticalAlignment=Alignment.CenterVertically){
        StatusDot(status.tone,7);Spacer(Modifier.width(7.dp))
        Text(status.label,style=MaterialTheme.typography.labelLarge.copy(fontSize=12.sp),color=c.ink)
    }
}
@Composable fun Note(text:String,color:Color=LocalHydra.current.muted)=Text(text,style=MaterialTheme.typography.bodySmall,color=color)
@Composable fun Hairline()=HorizontalDivider(color=LocalHydra.current.line)

@Composable fun PrimaryAction(text:String,onClick:()->Unit,modifier:Modifier=Modifier,enabled:Boolean=true){
    Button(onClick=onClick,enabled=enabled,modifier=modifier.fillMaxWidth().heightIn(min=52.dp),shape=RoundedCornerShape(16.dp)){Text(text,style=MaterialTheme.typography.labelLarge)}
}
@Composable fun SecondaryAction(text:String,onClick:()->Unit,modifier:Modifier=Modifier,enabled:Boolean=true){
    OutlinedButton(onClick=onClick,enabled=enabled,modifier=modifier.fillMaxWidth().heightIn(min=52.dp),shape=RoundedCornerShape(16.dp),
        border=BorderStroke(1.dp,LocalHydra.current.line.copy(alpha=.24f))){Text(text,style=MaterialTheme.typography.labelLarge,color=LocalHydra.current.ink)}
}
@Composable fun DangerAction(text:String,onClick:()->Unit,modifier:Modifier=Modifier){
    OutlinedButton(onClick=onClick,modifier=modifier.fillMaxWidth().heightIn(min=52.dp),shape=RoundedCornerShape(16.dp),
        border=BorderStroke(1.dp,LocalHydra.current.danger.copy(alpha=.45f))){Text(text,style=MaterialTheme.typography.labelLarge,color=LocalHydra.current.danger)}
}

/** A whole-row switch: the row is the touch target and announces as a switch. */
@Composable fun SettingSwitch(title:String,detail:String?,checked:Boolean,onChange:(Boolean)->Unit,enabled:Boolean=true){
    Row(Modifier.fillMaxWidth().heightIn(min=52.dp).toggleable(value=checked,enabled=enabled,role=Role.Switch,onValueChange=onChange),verticalAlignment=Alignment.CenterVertically){
        Column(Modifier.weight(1f).padding(end=Space.m)){
            Text(title,style=MaterialTheme.typography.bodyLarge)
            if(detail!=null)Note(detail)
        }
        Switch(checked=checked,onCheckedChange=null,enabled=enabled)
    }
}
@Composable fun ChoiceRow(title:String,detail:String?,selected:Boolean,onClick:()->Unit,enabled:Boolean=true){
    val c=LocalHydra.current
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).selectable(selected=selected,enabled=enabled,role=Role.RadioButton,onClick=onClick),verticalAlignment=Alignment.CenterVertically){
        RadioButton(selected=selected,onClick=null,enabled=enabled)
        Spacer(Modifier.width(Space.m))
        Column(Modifier.weight(1f)){
            Text(title,style=MaterialTheme.typography.bodyLarge,color=if(enabled)c.ink else c.muted)
            if(detail!=null)Note(detail)
        }
    }
}
@Composable fun KeyValue(label:String,value:String,valueColor:Color=LocalHydra.current.ink){
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        Overline(label,Modifier.weight(1f))
        Text(value,style=MaterialTheme.typography.bodyMedium.copy(fontFamily=Mono,fontSize=12.5.sp),color=valueColor)
    }
}
/** One step of a plan or report: number, label, real outcome. */
@Composable fun StepRow(index:Int,label:String,status:String?,tone:Tone){
    val c=LocalHydra.current
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants=true){},verticalAlignment=Alignment.Top){
        Box(Modifier.size(26.dp).border(1.dp,c.tone(tone).copy(alpha=.5f),CircleShape),contentAlignment=Alignment.Center){
            Text("$index",style=MaterialTheme.typography.labelSmall.copy(letterSpacing=0.sp),color=c.tone(tone))
        }
        Spacer(Modifier.width(Space.m))
        Column(Modifier.weight(1f).padding(top=3.dp)){
            Text(label,style=MaterialTheme.typography.bodyMedium)
            if(status!=null)Text(status,style=MaterialTheme.typography.bodySmall,color=c.tone(tone))
        }
    }
}
