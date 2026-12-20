package dev.husoelrey.kernelsight.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

data class ShellResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String
)

/**
 * Strictly read-only root shell helper (KernelSU / Magisk `su`).
 */
object RootShell {

    suspend fun execRoot(script: String, timeoutSec: Long = 8L): ShellResult =
        withContext(Dispatchers.IO) {
            try {
                val pb = ProcessBuilder("su")
                val proc = pb.start()

                proc.outputStream.bufferedWriter().use { writer ->
                    writer.write(script)
                    writer.write("\nexit\n")
                    writer.flush()
                }

                val stdoutBuilder = StringBuilder()
                val stderrBuilder = StringBuilder()

                val tOut = Thread {
                    try {
                        BufferedReader(InputStreamReader(proc.inputStream)).use { br ->
                            var line: String?
                            while (br.readLine().also { line = it } != null) {
                                stdoutBuilder.append(line).append('\n')
                            }
                        }
                    } catch (_: Exception) {
                        // Stream closed on timeout / destroyForcibly
                    }
                }
                val tErr = Thread {
                    try {
                        BufferedReader(InputStreamReader(proc.errorStream)).use { br ->
                            var line: String?
                            while (br.readLine().also { line = it } != null) {
                                stderrBuilder.append(line).append('\n')
                            }
                        }
                    } catch (_: Exception) {
                        // Stream closed on timeout / destroyForcibly
                    }
                }
                tOut.start()
                tErr.start()

                val finished = proc.waitFor(timeoutSec, TimeUnit.SECONDS)
                if (!finished) {
                    proc.destroyForcibly()
                    return@withContext ShellResult(-1, stdoutBuilder.toString(), "Root command timed out")
                }
                tOut.join(1000)
                tErr.join(1000)

                ShellResult(proc.exitValue(), stdoutBuilder.toString().trim(), stderrBuilder.toString().trim())
            } catch (e: Exception) {
                ShellResult(-1, "", e.message ?: "Failed to execute su")
            }
        }
}
