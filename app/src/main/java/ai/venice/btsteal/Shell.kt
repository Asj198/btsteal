package ai.venice.btsteal

import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

object Shell {
    fun pingBinder(): Boolean = Shizuku.pingBinder()

    fun checkPermission(): Boolean =
        pingBinder() && Shizuku.checkSelfPermission() == android.content.pm.PackageManager.PERMISSION_GRANTED

    fun requestPermission(requestCode: Int) {
        if (pingBinder()) Shizuku.requestPermission(requestCode)
    }

    fun run(command: String): String {
        if (!checkPermission()) return "Shizuku permission unavailable"
        val process = Shizuku.newProcess(arrayOf("sh", "-c", command), null, null)
        val stdout = BufferedReader(InputStreamReader(process.inputStream)).readText()
        val stderr = BufferedReader(InputStreamReader(process.errorStream)).readText()
        process.waitFor(15, TimeUnit.SECONDS)
        val exit = process.exitValueOrZero()
        return listOf(stdout, stderr).filter { it.isNotBlank() }
            .joinToString("\n").ifBlank { "exit=$exit" }
    }

    fun addListener(listener: Shizuku.OnRequestPermissionResultListener) =
        Shizuku.addRequestPermissionResultListener(listener)

    fun removeListener(listener: Shizuku.OnRequestPermissionResultListener) =
        Shizuku.removeRequestPermissionResultListener(listener)

    private fun Process.exitValueOrZero(): Int =
        try {
            exitValue()
        } catch (_: IllegalThreadStateException) {
            destroy()
            -1
        }
}
