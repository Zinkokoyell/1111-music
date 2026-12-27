package com.zerowaste.music.voice

import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService

class ZeroWasteVoiceInteractionSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle): VoiceInteractionSession =
        object : VoiceInteractionSession(this@ZeroWasteVoiceInteractionSessionService) {
            override fun onShow(args: Bundle?, showFlags: Int) {
                super.onShow(args, showFlags)
                hide()
                this@ZeroWasteVoiceInteractionSessionService.startActivity(
                    Intent(
                        this@ZeroWasteVoiceInteractionSessionService,
                        VoiceHeadsetTriggerActivity::class.java
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                )
                finish()
            }
        }
}
