package microbench.mill.itest

import utest.*

/** Source changes reach the harness: added classes appear and deleted classes disappear, with no stale entries. */
object IncrementalTests extends TestSuite:

  def tests: Tests = Tests {
    test("addAndRemove") {
      val tester = Example.tester()
      try
        def listed(platform: String) =
          val result = tester.eval(Seq(s"bench.$platform.microbench", "-l"), mergeErrIntoOut = true)
          assert(result.isSuccess)
          Example.listed(result.out)
        end listed

        assert(listed("js").contains("example.InheritedBenchmark.run"))

        val sources = tester.workspacePath / "bench" / "src" / "example"
        os.remove(sources / "Inherited.scala")
        os.write(
          sources / "AddedBenchmark.scala",
          """|package example
             |
             |import microbench.*
             |
             |@State(Scope.Thread)
             |class AddedBenchmark:
             |  @Benchmark def added(): Int = 2
             |""".stripMargin
        )

        for platform <- Seq("jvm", "js") do
          val names = listed(platform)
          assert(names.contains("example.AddedBenchmark.added"))
          assert(!names.exists(_.startsWith("example.InheritedBenchmark")))
        end for
      finally tester.close()
      end try
    }
  }

end IncrementalTests
