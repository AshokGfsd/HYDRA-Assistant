package com.hydra.assistant

/** Pure policy for media-session choice and conservative outcome observation. */
data class PlayerChoice(val id:String,val playing:Boolean)
data class TrackIdentity(val mediaId:String="",val queueId:Long=-1,val title:String="",val artist:String="")
object MediaPolicy {
    fun choose(players:List<PlayerChoice>):String? {
        if(players.size==1)return players.single().id
        return players.filter{it.playing}.singleOrNull()?.id
    }
    fun trackChanged(before:TrackIdentity,after:TrackIdentity):Boolean{
        if(before.mediaId.isNotBlank()&&after.mediaId.isNotBlank()&&before.mediaId!=after.mediaId)return true
        if(before.queueId>=0&&after.queueId>=0&&before.queueId!=after.queueId)return true
        return before.title.isNotBlank()&&after.title.isNotBlank()&&
            (before.title!=after.title||(before.artist.isNotBlank()&&after.artist.isNotBlank()&&before.artist!=after.artist))
    }
    // No guessed country code. WhatsApp requires full international number.
    fun internationalNumber(value:String):String? {
        val normalized=value.replace(Regex("[ ()-]"),"")
        return normalized.takeIf{it.matches(Regex("^\\+[1-9][0-9]{6,14}$"))}?.drop(1)
    }
}
