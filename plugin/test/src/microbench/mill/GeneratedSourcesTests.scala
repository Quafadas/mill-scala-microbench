package microbench.mill

import utest.*

object GeneratedSourcesTests extends TestSuite:

  def tests: Tests = Tests {
    test("typeReference") {
      assert(GeneratedSources.typeReference("a.b.C") == "_root_.a.b.C")
      assert(GeneratedSources.typeReference("my-pkg.type.C") == "_root_.`my-pkg`.`type`.C")
    }

    test("benchmarkMain") {
      val source = GeneratedSources.benchmarkMain(Seq("a.One", "b.Two"))
      assert(source.contains("package microbench.generated"))
      assert(source.contains("object BenchmarkMain"))
      assert(source.contains("_root_.microbench.run(args.toSeq)("))
      assert(source.contains("_root_.microbench.suite[_root_.a.One],"))
      assert(source.contains("_root_.microbench.suite[_root_.b.Two],"))
    }

    test("nativeVersion") {
      assert(MicrobenchNativeModule.olderThan("0.5.12", "0.5.13"))
      assert(MicrobenchNativeModule.olderThan("0.4.17", "0.5.13"))
      assert(!MicrobenchNativeModule.olderThan("0.5.13", "0.5.13"))
      assert(!MicrobenchNativeModule.olderThan("0.5.14-RC1", "0.5.13"))
      assert(!MicrobenchNativeModule.olderThan("0.6.0", "0.5.13"))
    }
  }

end GeneratedSourcesTests
