package pl.silentgallery.test

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/**
 * Only the child JVM is halted. Each run uses a private, disposable directory.
 * No shutdown hooks or finally blocks run in that process.
 */
object Restart {
 private const val HALTED = 76
 private fun testPass() = "Stara fraza do testu".toCharArray()
 private val original get() = File("tests/alpha4-sample.sg")
 private fun stop(): Nothing {
  Runtime.getRuntime().halt(HALTED)
  error("halt returned")
 }
 private fun child(root: File, phase: String) {
  check(root.name.startsWith("sg-restart-") && File(root, "fixture").isFile)
  val dir = File(root, "safe")
  when (phase) {
   "restore" -> original.inputStream().use { input ->
    Vault.restore(input, File(root, "retry"), testPass()) {
     val stage = root.listFiles()!!.single { it.name.startsWith("restore-") }
     if (stage.listFiles()!!.count { it.length() > 0 } >= 3) stop()
     true
    }
   }
   "index" -> Vault.open(dir, testPass()).use { v ->
    v.save(v.list() + Item(name="nowa", type="note", body="przed zapisem")) {
     check(File(dir, "index.part").length() > 0)
     stop()
    }
   }
   "import" -> Vault.open(dir, testPass()).use { v ->
    val media = Item(name="próba", type="text/plain")
    v.add(media, ByteArray(150000) { 90 }.inputStream()) {
     if (File(dir, media.id).isFile) stop()
     true
    }
   }
   "password" -> Vault.open(dir, testPass()).use { v ->
    v.changePassword(testPass(), "Druga testowa fraza 123".toCharArray()) {
     if (File(dir, "key.part").length() == 76L) stop()
     true
    }
   }
   else -> error(phase)
  }
  error("Checkpoint not reached")
 }
 private fun verify(dir: File) = Vault.open(dir, testPass()).use { vault ->
  check(vault.list().single { it.type=="note" }.body=="Łódź")
  val jpg = ByteArrayOutputStream()
  vault.export(vault.list().single { it.album=="Dom" }, jpg)
  check(jpg.toByteArray().contentEquals(File("robolectric/test.jpg").readBytes()))
  val out = ByteArrayOutputStream()
  vault.backup(out)
  check(out.toByteArray().contentEquals(original.readBytes()))
 }
 @JvmStatic fun main(args: Array<String>) {
  if (args.size == 2) return child(File(args[0]), args[1])
  require(args.isEmpty())
  val root = Files.createTempDirectory("sg-restart-").toFile()
  try {
   check(File(root, "fixture").createNewFile())
   val dir = File(root,"safe")
   original.inputStream().use { Vault.restore(it, dir, testPass()) }
   for (phase in listOf("restore", "index", "import", "password")) {
    val child = ProcessBuilder(File(System.getProperty("java.home"),"bin/java").path, "-Xmx192m",
      "-cp", System.getProperty("java.class.path"), Restart::class.java.name, root.path, phase)
      .inheritIO().start()
    if (!child.waitFor(90,TimeUnit.SECONDS)) {
     child.destroyForcibly().waitFor()
     error("timeout $phase")
    }
    check(child.exitValue()==HALTED) { "wrong exit for $phase" }
    verify(dir)
    if (phase=="restore") {
     val retry=File(root,"retry")
     check(!retry.exists())
     original.inputStream().use { Vault.restore(it, retry, testPass()) }
     verify(retry)
    }
    println("PASS JVM process stop during $phase, reopened previous vault, exact JPEG and archive" +
      if (phase=="restore") ", retry passed" else "")
   }
   val ids = Vault.open(dir,testPass()).use { v -> v.list().map { it.id } }
   val extras = dir.listFiles()!!.filter { file ->
    file.name !in setOf("index","key") && file.name !in ids
   }
   println("Observed after four stops: ${root.listFiles()!!.count { it.name.startsWith("restore-") }} restore directory, "+
     "${extras.count { it.name.endsWith(".part") }} partial files and ${extras.count { !it.name.endsWith(".part") }} unindexed object")
   Vault.open(dir,testPass()).use { v ->
    val entry = Item(name="ponowna próba",type="text/plain")
    v.add(entry, "ponowna próba".byteInputStream())
    check(v.list().first()==entry)
    v.changePassword(testPass(), "Druga testowa fraza 123".toCharArray())
   }
   Vault.open(dir,"Druga testowa fraza 123".toCharArray()).use { v ->
    check(v.list().size==3 && v.list().first().name=="ponowna próba")
   }
   println("PASS subsequent import, password change and new login")
  } finally { root.deleteRecursively() }
 }
}
