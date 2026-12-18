package ai.venice.btsteal

import rikka.shizuku.Shizuku
import java.util.concurrent.TimeUnit

object Shell {
    private val newProcessMethod by lazy {
        Shizuku::class.java.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java
        ).apply { isAccessible = true }
    }

    fun pingBinder(): Boolean = Shizuku.pingBinder()

    fun checkPermission(): Boolean =
        pingBinder() && Shizuku.checkSelfPermission() == android.content.pm.PackageManager.PERMISSION_GRANTED

    fun requestPermission(requestCode: Int) {
        if (pingBinder()) Shizuku.requestPermission(requestCode)
    }

    fun run(command: String): String {
        if (!checkPermission()) return "Shizuku permission unavailable"
        val process = try {
            newProcessMethod.invoke(null, arrayOf("sh", "-c", command), null, null) as Process
        } catch (e: Exception) {
            return "spawn failed: ${e.javaClass.simpleName}"
        }
        val out = StringBuilder()
        val err = StringBuilder()
        val drain = Thread {
            try {
                process.inputStream.bufferedReader().lineSequence().forEach { out.appendLine(it) }
            } catch (_: Exception) {
            }
            try {
                process.errorStream.bufferedReader().lineSequence().forEach { err.appendLine(it) }
            } catch (_: Exception) {
            }
        }
        drain.isDaemon = true
        drain.start()
        drain.join(15_000)
        val finished = try {
            process.waitFor(500, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            false
        }
        if (!finished) {
            process.destroy()
            return "timeout: $command\n$out"
        }
        return listOf(out.toString(), err.toString())
            .filter { it.isNotBlank() }
            .joinToString("\n")
            .ifBlank { "exit=${process.exitValue()}" }
    }

    fun addListener(listener: Shizuku.OnRequestPermissionResultListener) =
        Shizuku.addRequestPermissionResultListener(listener)

    fun removeListener(listener: Shizuku.OnRequestPermissionResultListener) =
        Shizuku.removeRequestPermissionResultListener(listener)
}
