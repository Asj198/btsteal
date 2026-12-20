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
            val invoked = newProcessMethod.invoke(
                null,
                arrayOf("sh", "-c", "{ $command; } 2>&1"),
                null,
                null
            )
            if (invoked == null) return "null process"
            invoked as Process
        } catch (e: Exception) {
            return "spawn failed: ${e.javaClass.simpleName}"
        }
        val output = StringBuilder()
        val drain = Thread {
            try {
                process.inputStream.bufferedReader().lineSequence().forEach { output.appendLine(it) }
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
            return "exit=?\ntimeout: $command\n$output"
        }
        val exitCode = try {
            process.exitValue()
        } catch (_: IllegalArgumentException) {
            return "exit=?"
        } catch (_: IllegalStateException) {
            return "exit=?"
        }
        return output.toString().ifBlank { "exit=$exitCode" }
    }

    fun addListener(listener: Shizuku.OnRequestPermissionResultListener) =
        Shizuku.addRequestPermissionResultListener(listener)

    fun removeListener(listener: Shizuku.OnRequestPermissionResultListener) =
        Shizuku.removeRequestPermissionResultListener(listener)
}
