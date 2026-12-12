package microbench.mill

import mill.*
import mill.api.Args
import mill.scalalib.*

/** JVM benchmarks, measured by SMH's own harness, as on Scala Native and Scala.js.
  *
  * The harness runs in a forked JVM started with this module's `forkArgs` and `forkEnv`. SMH starts its measurement
  * forks with the same JVM options, so options such as `--add-modules jdk.incubator.vector` reach the measured code.
  */
trait MicrobenchJvmModule extends MicrobenchModule:
  outer =>

  /** Compiles the generated entry point after this module's benchmark classes. */
  object microbenchHarness extends ScalaModule:
    override def scalaVersion = outer.scalaVersion()
    override def javaHome = outer.javaHome()
    override def moduleDeps = Seq(outer)
    override def generatedSources = Task(microbenchMainSources())
    override def mainClass = Some(GeneratedSources.MainClass)
    override def forkArgs = outer.forkArgs()
    override def forkEnv = outer.forkEnv()
  end microbenchHarness

  def microbench(args: Args): Command[Unit] = Task.Command(exclusive = true) {
    MicrobenchModule.requireClasses(microbenchClasses())
    val classpath = microbenchHarness.runClasspath().map(_.path).filter(os.exists)
    val javaExe = mill.util.Jvm.javaExe(javaHome().map(_.path))
    val command = Seq(javaExe) ++ forkArgs() ++ Seq(
      "-cp",
      classpath.mkString(java.io.File.pathSeparator),
      GeneratedSources.MainClass
    ) ++ args.value
    MicrobenchModule.runProcess(command, microbenchWorkingDir(), allForkEnv())
  }
end MicrobenchJvmModule
