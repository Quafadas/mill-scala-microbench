package microbench.mill.itest

import mill.testkit.IntegrationTester

/** A fresh copy of `itest/resources/example`, built with the locally published plugin. */
object Example:

  def tester(): IntegrationTester =
    val resources = os.Path(sys.env("MILL_TEST_RESOURCE_DIR"))
    val tester = IntegrationTester(
      daemonMode = true,
      workspaceSourcePath = resources / "example",
      millExecutable = os.Path(sys.env("MILL_EXECUTABLE_PATH"))
    )
    tester.modifyFile(
      tester.workspacePath / "build.mill",
      _.replace("PLUGIN_VERSION", sys.env("MICROBENCH_PLUGIN_VERSION"))
    )
    tester
  end tester

  /** Options for a run that takes seconds: results are meaningless, but every code path runs. */
  val QuickRun = Seq("-wi", "1", "-i", "1", "-f", "1", "-w", "100ms", "-r", "100ms")

  /** Names of the benchmarks in a `-rf json` result file. */
  def benchmarkNames(json: os.Path): Seq[String] =
    ujson.read(os.read(json)).arr.map(_("benchmark").str).distinct.sorted.toSeq

  /** Lines of `-l` output that name a benchmark. */
  def listed(output: String): Seq[String] =
    output.linesIterator.map(_.trim).filter(_.startsWith("example.")).map(_.takeWhile(_ != ' ')).toSeq.sorted

end Example
