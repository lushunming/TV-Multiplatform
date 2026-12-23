package com.corner.init

import com.corner.catvodcore.util.Paths
import com.corner.util.OperatingSystem
import com.corner.util.UserDataDirProvider
import org.slf4j.LoggerFactory
import java.io.File
import java.io.IOException
import java.net.Socket
import kotlin.concurrent.thread

private val log = LoggerFactory.getLogger("LuProxy")

/**
 * 加载并启动 LuProxy 本地代理服务（catvod 的 video_proxy_server_rust，监听 12345）。
 * [start] 会阻塞到端口就绪，因此必须在加载线上 spider jar 之前调用；
 * StartServer() 本身永不返回，所以放到 daemon 线程执行，避免阻止 JVM 退出（尤其是 AOT 训练运行）。
 */
object LuProxy {
    private const val SERVER_PORT = 12345

    @Volatile
    private var started = false

    /** 阻塞直到本地代理可连接；失败只记日志并返回，不抛异常。 */
    @Synchronized
    fun start() {
        if (started) return
        // AOT 训练运行只用于加载类生成 CDS，启动 native 代理会让训练进程无法退出
        if (System.getProperty("compose.aot.training-run") == "true") {
            log.info("AOT 训练运行，跳过 LuProxy 启动")
            return
        }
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
        waitForServer()
        log.info("LuProxy 服务已启动，代理端口 {}", SERVER_PORT)
    }

    private fun waitForServer(timeoutMillis: Long = 15_000) {
        val deadline = System.nanoTime() + timeoutMillis * 1_000_000L
        while (System.nanoTime() < deadline) {
            try {
                Socket("127.0.0.1", SERVER_PORT).use { return }
            } catch (_: IOException) {
                Thread.sleep(100)
            }
        }
        log.warn("LuProxy 端口 {} 在 {}ms 内未就绪", SERVER_PORT, timeoutMillis)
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
