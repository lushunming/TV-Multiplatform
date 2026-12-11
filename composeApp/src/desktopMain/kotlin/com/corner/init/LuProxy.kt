package com.corner.init

import com.corner.catvodcore.util.Paths
import com.corner.util.OperatingSystem
import com.corner.util.UserDataDirProvider
import org.slf4j.LoggerFactory
import java.io.File
import kotlin.concurrent.thread

private val log = LoggerFactory.getLogger("LuProxy")

/**
 * 加载并启动 LuProxy 本地代理服务（catvod 的 video_proxy_server_rust，监听 12345）。
 * StartServer() 是阻塞的，必须放在后台线程；加载失败只记日志，不影响应用启动。
 */
object LuProxy {
    private const val LIB_NAME = "video_proxy_server_rust"
    private const val SERVER_PORT = 12345

    private var started = false

    @Synchronized
    fun start() {
        if (started) return
        started = true
        val libFile = locateLib() ?: run {
            log.warn("未找到 LuProxy native 库（{}/{}）", Paths.userDataRoot(), libName())
            return
        }
        try {
            System.load(libFile.absolutePath)
        } catch (e: Throwable) {
            log.error("加载 LuProxy native 库失败: {}", libFile.absolutePath, e)
            return
        }
        thread(name = "LuProxy", isDaemon = true) {
            try {
                com.github.catvod.spider.LuProxyNative().StartServer()
            } catch (e: Throwable) {
                log.error("LuProxy 服务异常退出", e)
            }
        }
        log.info("LuProxy 服务已启动，代理端口 {}", SERVER_PORT)
    }

    /**
     * 优先用安装目录 app/<os>/ 下的库（随发行版分发），IDE 运行时退回源码里的 appResources。
     */
    private fun locateLib(): File? {
        val osDir = when (UserDataDirProvider.currentOs) {
            OperatingSystem.Windows -> "windows"
            OperatingSystem.Linux -> "linux"
            OperatingSystem.MacOS -> "macos"
            else -> return null
        }
        val candidates = listOfNotNull(
            Paths.userDataRoot().resolve(osDir).resolve(libName()).takeIf { it.isFile },
            File("src/desktopMain/appResources/$osDir/${libName()}").takeIf { it.isFile },
        )
        return candidates.firstOrNull()
    }

    private fun libName(): String {
        val os = System.getProperty("os.name").orEmpty().lowercase()
        val arch = if (System.getProperty("os.arch") == "aarch64") "arm64" else "amd64"
        return when {
            os.contains("win") -> "server-windows-$arch.dll"
            os.contains("mac") -> "server-darwin-$arch.dylib"
            else -> "server-linux-$arch.so"
        }
    }
}
