package example

import microbench.*

@Platforms(Array(Platform.JVM), reason = "Exercises @Platforms")
@State(Scope.Thread)
class JvmOnlyBenchmark:
  @Benchmark def jvmOnly(): Int = 1
