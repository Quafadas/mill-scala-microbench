package microbench.mill

import mill.*
import mill.api.Args
import mill.scalajslib.*
import mill.scalajslib.api.*

/** Scala.js benchmarks, fully optimised (`fullLinkJS`) as an ES module and run under Node.js.
  *
  * Started with plain `node`, the linked module starts itself again under SMH's embedded Node.js host, which runs the
  * forks.
  */
trait MicrobenchJsModule extends MicrobenchModule with ScalaJSModule:
  outer =>

  /** The Node.js executable. */
  def microbenchNode: T[String] = Task("node")

  /** Node.js options, placed before the module path. */
  def microbenchNodeOptions: T[Seq[String]] = Task(Seq.empty[String])

  /** Compiles and links the generated entry point after this module's benchmark classes. */
  object microbenchHarness extends ScalaJSModule:
    override def scalaVersion = outer.scalaVersion()
    override def scalaJSVersion = outer.scalaJSVersion()
    override def scalaJSOrganization = outer.scalaJSOrganization()
    override def esFeatures = outer.esFeatures()
    override def moduleDeps = Seq(outer)
    override def generatedSources = Task(microbenchMainSources())
    override def mainClass = Some(GeneratedSources.MainClass)

    override def moduleKind = Task(ModuleKind.ESModule)
    override def moduleSplitStyle = Task(ModuleSplitStyle.FewestModules)
    // Node.js reads `.mjs` files as ES modules without a package.json.
    override def scalaJSOutputPatterns = Task(OutputPatterns.fromJSFile("%s.mjs"))
  end microbenchHarness

  def microbench(args: Args): Command[Unit] = Task.Command(exclusive = true) {
    MicrobenchModule.requireClasses(microbenchClasses())
    val report = microbenchHarness.fullLinkJS()
    val module = report.publicModules.toSeq match
      case Seq(single) => report.dest.path / single.jsFileName
      case other =>
        Task.fail(s"Expected exactly one public JS module, found ${other.map(_.moduleID).mkString("[", ", ", "]")}")
    val options = microbenchNodeOptions()
    val collectsGarbage = args.value.sliding(2).contains(Seq("-gc", "true"))
    val exposeGc = if collectsGarbage && !options.contains("--expose-gc") then Seq("--expose-gc") else Nil
    val command = Seq(microbenchNode()) ++ options ++ exposeGc ++ Seq(module.toString) ++ args.value
    MicrobenchModule.runProcess(command, microbenchWorkingDir(), forkEnv())
  }
end MicrobenchJsModule
