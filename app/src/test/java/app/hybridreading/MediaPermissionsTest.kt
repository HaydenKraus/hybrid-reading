package app.hybridreading

import android.Manifest
import android.app.Activity
import android.app.Application
import android.net.Uri
import android.view.View
import android.webkit.PermissionRequest
import android.webkit.WebView
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MediaPermissionsTest {
    private val media = MediaPermissions()
    private lateinit var view: Page
    private lateinit var application: Application

    private class Page(activity: Activity) : WebView(activity) {
        var address = "https://example.org/page"

        override fun getUrl(): String = address

        override fun isShown(): Boolean = visibility == View.VISIBLE

        override fun getWindowVisibility(): Int = View.VISIBLE
    }

    private class CameraRequest(private val address: String = "https://example.org") : PermissionRequest() {
        var granted = false
        var denied = false

        override fun getOrigin(): Uri = Uri.parse(address)

        override fun getResources(): Array<String> = arrayOf(RESOURCE_VIDEO_CAPTURE)

        override fun grant(resources: Array<out String>) {
            granted = true
        }

        override fun deny() {
            denied = true
        }
    }

    @Before
    fun setup() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        application = activity.application
        view = Page(activity)
        media.activate(view)
    }

    @Test
    fun hiddenPageCannotReceivePermission() {
        val request = CameraRequest()
        view.visibility = View.INVISIBLE
        media.request(view, request)
        assertTrue(request.denied)
        assertNull(media.prompt)
    }

    @Test
    fun compareOriginsBySchemeHostAndPort() {
        assertTrue(sameHttpsOrigin("https://EXAMPLE.org:443/path", "https://example.org"))
        assertFalse(sameHttpsOrigin("https://example.org:8443", "https://example.org"))
        assertFalse(sameHttpsOrigin("https://a@example.org", "https://example.org"))
        assertFalse(sameHttpsOrigin("http://example.org", "http://example.org"))
        assertFalse(sameHttpsOrigin(null, null))
    }

    @Test
    fun appPermissionDoesNotReplaceSiteConfirmation() {
        shadowOf(application).grantPermissions(Manifest.permission.CAMERA)
        val foreign = CameraRequest("https://other.example.org")
        media.request(view, foreign)
        assertTrue(foreign.denied)
        val request = CameraRequest()
        media.request(view, request)
        assertSame(request, media.prompt)
        assertFalse(request.granted)
        media.approve(request) { error("Already granted") }
        assertTrue(request.granted)
        val next = CameraRequest()
        media.request(view, next)
        media.deny(next)
        assertTrue(next.denied)
    }

    @Test
    fun navigationWhileSystemDialogIsOpenPreventsGrant() {
        shadowOf(application).denyPermissions(Manifest.permission.CAMERA)
        val request = CameraRequest()
        media.request(view, request)
        assertSame(request, media.prompt)
        media.approve(request) {}
        assertFalse(request.denied)
        view.address = "https://other.example.org"
        shadowOf(application).grantPermissions(Manifest.permission.CAMERA)
        media.systemResult(mapOf(Manifest.permission.CAMERA to true))
        assertTrue(request.denied)
        assertFalse(request.granted)
    }

    @Test
    fun cancelledSystemRequestCannotGrantAccessToNextPage() {
        shadowOf(application).denyPermissions(Manifest.permission.CAMERA)
        val request = CameraRequest()
        media.request(view, request)
        assertSame(request, media.prompt)
        media.approve(request) {}
        assertFalse(request.denied)
        media.cancel(request)
        val next = CameraRequest()
        media.request(view, next)
        assertTrue(next.denied)
        media.systemResult(mapOf(Manifest.permission.CAMERA to true))
        assertFalse(request.granted)
        assertFalse(request.denied)
        assertNull(media.prompt)
    }
}
