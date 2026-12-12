package microbench.mill.itest

import utest.*

/** Discovery, listing and a short run on every platform, against one shared workspace. */
object ExampleTests extends TestSuite:

  private lazy val tester = Example.tester()

  override def utestAfterAll(): Unit = tester.close()

  private val Shared = Seq("example.InheritedBenchmark.run", "example.SumBenchmark.sum")
  private val JvmOnly = "example.JvmOnlyBenchmark.jvmOnly"
  private val Vector = "example.VectorBenchmark.species"

  private def run(platform: String, args: String*) =
    val result = tester.eval(Seq(s"bench.$platform.microbench") ++ args, mergeErrIntoOut = true)
    assert(result.isSuccess)
    result.out
  end run

  def tests: Tests = Tests {

    test("discovery") {
      // Inherited @Benchmark found; abstract base and empty-package class skipped; src-jvm only on the JVM.
      val common = Seq("example.InheritedBenchmark", "example.JvmOnlyBenchmark", "example.SumBenchmark")
      for platform <- Seq("jvm", "js", "native") do
        val result = tester.eval(Seq("show", s"bench.$platform.microbenchClasses"), mergeErrIntoOut = true)
        assert(result.isSuccess)
        assert(result.out.contains("skipping DefaultPackageBenchmark"))
        val classes = tester.out(s"bench.$platform.microbenchClasses").value[Seq[String]]
        val expected = if platform == "jvm" then (common :+ "example.VectorBenchmark").sorted else common
        assert(classes == expected)
      end for
    }

    test("jvm") {
      // -l lists every class; @Platforms(JVM) is listed but only runs here.
      assert(Example.listed(run("jvm", "-l")) == (Shared :+ JvmOnly :+ Vector).sorted)
      // VectorBenchmark loads jdk.incubator.vector in the measured fork, so forkArgs must reach it.
      val output = run("jvm", Example.QuickRun ++ Seq("-rf", "json", "-rff", "jvm.json")*)
      assert(!output.contains("not representative"))
      val json = tester.workspacePath / "jvm.json"
      assert(Example.benchmarkNames(json) == (Shared :+ JvmOnly :+ Vector).sorted)
      val first = ujson.read(os.read(json)).arr.head
      assert(first("jvmArgs").arr.map(_.str).exists(_.contains("jdk.incubator.vector")))
    }

    test("js") {
      val output = run("js", Example.QuickRun ++ Seq("-rf", "json", "-rff", "js.json")*)
      assert(output.contains(s"SKIPPED: $JvmOnly"))
      assert(!output.contains("not representative"))
      val json = tester.workspacePath / "js.json"
      assert(Example.benchmarkNames(json) == Shared)
      assert(ujson.read(os.read(json)).arr.head("javascript")("optimization").str == "full")
    }

    test("native") {
      val output = run("native", Example.QuickRun ++ Seq("-rf", "json", "-rff", "native.json")*)
      assert(output.contains(s"SKIPPED: $JvmOnly"))
      assert(!output.contains("not representative"))
      val json = tester.workspacePath / "native.json"
      assert(Example.benchmarkNames(json) == Shared)
      val native = ujson.read(os.read(json)).arr.head("native")
      assert(native("mode").str == "release")
      assert(native("multithreading").str == "true")
    }
  }

end ExampleTests
