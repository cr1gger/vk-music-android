package local.vkprototype.vkweb

import android.content.Context
import android.system.Os
import android.system.OsConstants
import android.webkit.WebResourceRequest
import io.github.edsuns.adblockclient.AdBlockClient
import io.github.edsuns.adblockclient.ResourceType
import java.io.IOException

internal class VkAdBlock(context: Context) {
    private val engine by lazy {
        // This release of adblock-client ships 4 KiB-aligned native libraries.
        if (Os.sysconf(OsConstants._SC_PAGESIZE) != 4096L) return@lazy null
        try {
            val rules = context.assets.open("vk-adblock.txt").use { it.readBytes() }
            AdBlockClient("vk").apply { loadBasicData(rules) }
        } catch (_: IOException) {
            null
        } catch (_: LinkageError) {
            null
        }
    }

    @Synchronized
    fun blocks(request: WebResourceRequest, pageUrl: String): Boolean =
        engine?.matches(request.url.toString(), pageUrl, ResourceType.from(request))?.shouldBlock == true
}
