package it.ortix.calendario

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import it.ortix.calendario.cronologia.Componenti
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Fino ad Android 11 il servizio widget guarda il manifest, non lo stato cambiato dall'app: lì i cinque nascono accesi. */
@RunWith(RobolectricTestRunner::class)
class WidgetManifestTest {
    private val c: Context get() = ApplicationProvider.getApplicationContext()

    private fun declared() = Componenti.widgets.map {
        c.packageManager.getReceiverInfo(ComponentName(c, it), PackageManager.MATCH_DISABLED_COMPONENTS).enabled
    }.toSet()

    private fun states() = Componenti.widgets.map { c.packageManager.getComponentEnabledSetting(ComponentName(c, it)) }.toSet()

    private fun switch() {
        Componenti.apply(c, false)
        assertEquals(setOf(PackageManager.COMPONENT_ENABLED_STATE_DISABLED), states())
        Componenti.apply(c, true)
        assertEquals(setOf(PackageManager.COMPONENT_ENABLED_STATE_ENABLED), states())
    }

    @Test @Config(sdk = [28]) fun `fino ad Android 11 accesi nel manifest e spenti dall'app`() {
        assertEquals(setOf(true), declared())
        switch()
    }

    @Test @Config(sdk = [35]) fun `da Android 12 spenti nel manifest`() {
        assertEquals(setOf(false), declared())
        switch()
    }
}
