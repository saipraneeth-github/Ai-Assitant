package com.example.myassistant.skills

import android.content.ComponentCallbacks
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.example.myassistant.core.Match
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationSkillTest {
    private class RecordingContext : Context() {
        val started = mutableListOf<Intent>()
        override val filesDir: File get() = error("unused")
        override val cacheDir: File get() = error("unused")
        override val packageName: String get() = "com.example.myassistant"
        override val packageManager: PackageManager get() = error("unused")
        override val contentResolver: ContentResolver get() = error("unused")
        override val applicationContext: Context get() = this
        override fun getExternalFilesDir(type: String?): File? = null
        override fun startActivity(intent: Intent) { started += intent }
        override fun <T> getSystemService(serviceClass: Class<T>): T? = null
        override fun getSystemService(name: String): Any? = null
        override fun checkPermission(permission: String, pid: Int, uid: Int): Int = PackageManager.PERMISSION_GRANTED
        override fun registerComponentCallbacks(callbacks: ComponentCallbacks) {}
        override fun unregisterComponentCallbacks(callbacks: ComponentCallbacks) {}
    }

    private fun ctx(context: RecordingContext) = object : SkillContext {
        override val appContext: Context = context
    }

    @Test fun take_me_home_resolves_the_saved_address() = runTest {
        val context = RecordingContext()
        val navigation = NavigationSkill { label -> if (label == "home") "12 MG Road, Hyderabad" else null }
        val utterance = Utterance("Take me home")
        val response = navigation.run(ctx(context), utterance, navigation.match(utterance)!!)
        assertTrue(response.spoken.contains("12 MG Road, Hyderabad"))
        val uri = context.started.single().getData().toString()
        assertTrue(uri.startsWith("google.navigation:q="))
        assertTrue(uri.contains("MG"))
    }

    @Test fun unsaved_home_guides_the_user_to_save_it_first() = runTest {
        val context = RecordingContext()
        val navigation = NavigationSkill { null }
        val utterance = Utterance("Take me home")
        val response = navigation.run(ctx(context), utterance, navigation.match(utterance)!!)
        assertTrue(response.spoken.contains("Save your home address"))
        assertTrue(context.started.isEmpty())
    }

    @Test fun generic_destination_is_unchanged() = runTest {
        val context = RecordingContext()
        val navigation = NavigationSkill { null }
        val utterance = Utterance("Navigate to the airport")
        val response = navigation.run(ctx(context), utterance, navigation.match(utterance)!!)
        assertTrue(response.spoken.contains("the airport"))
        assertEquals(1, context.started.size)
    }

    @Test fun custom_saved_label_resolves() = runTest {
        val context = RecordingContext()
        val navigation = NavigationSkill { label -> if (label == "gym") "Anytime Fitness Kukatpally" else null }
        val utterance = Utterance("Take me to gym")
        val response = navigation.run(ctx(context), utterance, navigation.match(utterance)!!)
        assertTrue(response.spoken.contains("Anytime Fitness Kukatpally"))
        assertEquals(1, context.started.size)
    }
}
