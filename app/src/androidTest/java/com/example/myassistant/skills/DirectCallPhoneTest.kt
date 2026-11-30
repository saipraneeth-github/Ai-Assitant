package com.example.myassistant.skills

import android.Manifest
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DirectCallPhoneTest {
    @Test
    fun confirmed_call_uses_action_call_with_existing_or_new_permission() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Context>()
        for (initiallyGranted in listOf(true, false)) {
            var granted = initiallyGranted
            val launches = mutableListOf<Intent>()
            val context = object : ContextWrapper(app) {
                override fun checkPermission(permission: String, pid: Int, uid: Int): Int =
                    if (permission == Manifest.permission.CALL_PHONE) {
                        if (granted) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
                    } else super.checkPermission(permission, pid, uid)

                override fun startActivity(intent: Intent) { launches += intent }
            }
            val skillContext = object : SkillContext {
                override val appContext: Context = context
            }
            val skill = CallSkill(ContactResolver(app))
            val number = "+15550100001"
            val confirmation = skill.confirmCall(skillContext, Contact("Test contact", listOf(ContactNumber(number, "mobile"))))
            assertTrue(launches.isEmpty())
            val approved = checkNotNull(confirmation.pending).onReply(Utterance("yes"))
            if (!initiallyGranted) {
                assertEquals(Manifest.permission.CALL_PHONE, approved.needsPermission)
                assertTrue(launches.isEmpty())
                granted = true
                checkNotNull(approved.afterPermissionGranted).invoke()
            }
            val intent = launches.single()
            assertEquals(Intent.ACTION_CALL, intent.action)
            assertEquals("tel", intent.data?.scheme)
            assertEquals(number, intent.data?.schemeSpecificPart)
        }
    }
}
