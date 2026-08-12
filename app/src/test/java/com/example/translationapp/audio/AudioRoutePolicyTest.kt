package com.example.translationapp.audio

import android.media.AudioDeviceInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioRoutePolicyTest {
    @Test
    fun `headset mic types exclude output-only headphones`() {
        assertTrue(isHeadsetMicInputType(AudioDeviceInfo.TYPE_WIRED_HEADSET))
        assertTrue(isHeadsetMicInputType(AudioDeviceInfo.TYPE_USB_HEADSET))
        assertTrue(isHeadsetMicInputType(AudioDeviceInfo.TYPE_BLUETOOTH_SCO))
        assertTrue(isHeadsetMicInputType(AudioDeviceInfo.TYPE_BLE_HEADSET))
        assertFalse(isHeadsetMicInputType(AudioDeviceInfo.TYPE_WIRED_HEADPHONES))
        assertFalse(isHeadsetMicInputType(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP))
        assertFalse(isHeadsetMicInputType(AudioDeviceInfo.TYPE_BUILTIN_MIC))
    }
}
