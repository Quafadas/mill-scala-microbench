package microbench.mill

import mill.*
import mill.api.Args
import mill.scalanativelib.*
import mill.scalanativelib.api.*

/** Scala Native benchmarks, linked in release-full mode with multithreading and run as a native executable.
  *
  * The harness module takes its Scala Native version, garbage collector, LTO, target, and compile and link options from
  * this module. Only the release mode and multithreading are set for benchmarking.
  */
trait MicrobenchNativeModule extends MicrobenchModule with ScalaNativeModule:
  outer =>

  /** Release mode of the benchmark executable. SMH warns that results are not representative in debug mode. */
  def microbenchReleaseMode: T[ReleaseMode] = Task(ReleaseMode.ReleaseFull)

  /** Compiles and links the generated entry point after this module's benchmark classes. */
  object microbenchHarness extends ScalaNativeModule:
    override def scalaVersion = outer.scalaVersion()
    override def scalaNativeVersion = outer.scalaNativeVersion()
    override def moduleDeps = Seq(outer)
    override def generatedSources = Task(microbenchMainSources())
    override def mainClass = Some(GeneratedSources.MainClass)

    override def releaseMode = Task(outer.microbenchReleaseMode())
    override def nativeMultithreading = Task(Some(true))

    override def logLevel = outer.logLevel()
    override def nativeGC = outer.nativeGC()
    override def nativeLTO = outer.nativeLTO()
    override def nativeOptimize = outer.nativeOptimize()
    override def nativeTarget = outer.nativeTarget()
    override def nativeClang = outer.nativeClang()
    override def nativeClangPP = outer.nativeClangPP()
    override def nativeCompileOptions = outer.nativeCompileOptions()
    override def nativeLinkingOptions = outer.nativeLinkingOptions()
    override def nativeLinkStubs = outer.nativeLinkStubs()
    override def nativeEmbedResources = outer.nativeEmbedResources()
    override def nativeServiceProviders = outer.nativeServiceProviders()
  end microbenchHarness

  def microbench(args: Args): Command[Unit] = Task.Command(exclusive = true) {
    MicrobenchModule.requireClasses(microbenchClasses())
    MicrobenchNativeModule.checkVersion(scalaNativeVersion())
    val executable = microbenchHarness.nativeLink().path
    MicrobenchModule.runProcess(executable.toString +: args.value, microbenchWorkingDir(), forkEnv())
  }
end MicrobenchNativeModule

private[mill] object MicrobenchNativeModule:

  /** The Scala Native version SMH 1.0.x is built with. Consumers must be on this version or newer. */
  val MinimumVersion = "0.5.13"

  def checkVersion(version: String)(using ctx: mill.api.TaskCtx): Unit =
    if olderThan(version, MinimumVersion) then
      ctx.log.warn(
        s"scalaNativeVersion $version is older than $MinimumVersion, the version microbench is built with. " +
          s"Linking may fail; set scalaNativeVersion to $MinimumVersion or newer."
      )

  private def numbers(version: String): Seq[Int] =
    version.takeWhile(c => c.isDigit || c == '.').split('.').toSeq.filter(_.nonEmpty).map(_.toInt)

  def olderThan(version: String, minimum: String): Boolean =
    val (v, m) = (numbers(version), numbers(minimum))
    val width = math.max(v.length, m.length)
    val pairs = v.padTo(width, 0).zip(m.padTo(width, 0))
    pairs.find((a, b) => a != b).exists((a, b) => a < b)
  end olderThan

end MicrobenchNativeModule
