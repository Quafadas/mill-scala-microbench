package microbench.mill

import mill.*
import mill.api.Args
import mill.api.TaskCtx
import mill.scalalib.*

/** Benchmarks written with JMH annotations, run by the Scala MicroBenchmark Harness (SMH).
  *
  * Benchmark classes live in this module's ordinary sources. A nested `microbenchHarness` module, defined by each
  * platform trait, compiles a generated `BenchmarkMain` that registers every benchmark class with `microbench.suite`
  * and passes the command line to `microbench.run`.
  *
  * Mix in one of [[MicrobenchJvmModule]], [[MicrobenchJsModule]] or [[MicrobenchNativeModule]], not this trait alone.
  */
trait MicrobenchModule extends ScalaModule:

  /** Version of `io.github.wojciechmazur::microbench`. */
  def microbenchVersion: T[String] = Task("1.0.1")

  override def mvnDeps: T[Seq[Dep]] = Task {
    super.mvnDeps() :+ mvn"io.github.wojciechmazur::microbench::${microbenchVersion()}"
  }

  /** Fully-qualified names of the benchmark classes to register.
    *
    * By default these are found in this module's TASTy: concrete top-level classes, in a named package, that declare or
    * inherit a method annotated with `@Benchmark`. Override with a literal list to pick classes by hand.
    */
  def microbenchClasses: T[Seq[String]] = Task {
    val inspector = defaultResolver().classpath(
      Seq(mvn"org.scala-lang::scala3-tasty-inspector:${scalaVersion()}")
    )
    Discovery.run(
      classes = compile().classes.path,
      inspectorClasspath = inspector.map(_.path),
      compileClasspath = compileClasspath().map(_.path),
      javaHome = javaHome().map(_.path)
    )
  }

  /** Working directory of the benchmark process, against which relative paths such as `-rff out.json` resolve. */
  def microbenchWorkingDir: T[os.Path] = Task(forkWorkingDir())

  /** Runs the benchmarks. Takes JMH's command-line options, e.g. `MyBench -wi 3 -i 5 -f 1 -rf json -rff out.json`. */
  def microbench(args: Args): Command[Unit]

  /** Writes `BenchmarkMain.scala` for the harness module's `generatedSources`. */
  protected def microbenchMainSources: Task[Seq[PathRef]] = Task.Anon {
    val classes = microbenchClasses()
    os.write.over(Task.dest / "BenchmarkMain.scala", GeneratedSources.benchmarkMain(classes), createFolders = true)
    Seq(PathRef(Task.dest))
  }

end MicrobenchModule

private[mill] object MicrobenchModule:

  /** Runs a benchmark process with inherited output. SMH forks start it again, so its output is never captured. */
  def runProcess(command: Seq[String], cwd: os.Path, env: Map[String, String] = Map.empty)(using ctx: TaskCtx): Unit =
    ctx.log.debug(s"Running ${command.mkString(" ")}")
    val result = os
      .proc(command)
      .call(cwd = cwd, env = env, stdin = os.Inherit, stdout = os.Inherit, stderr = os.Inherit, check = false)
    if result.exitCode != 0 then Task.fail(s"Benchmark process exited with code ${result.exitCode}")
    end if
  end runProcess

  /** Fails early with a clear message, rather than running a harness with nothing in it. */
  def requireClasses(classes: Seq[String])(using ctx: TaskCtx): Unit =
    if classes.isEmpty then
      Task.fail(
        "No benchmark classes found. Benchmarks are concrete top-level classes, in a named package, with a " +
          "method annotated @Benchmark; or set microbenchClasses explicitly."
      )

end MicrobenchModule
