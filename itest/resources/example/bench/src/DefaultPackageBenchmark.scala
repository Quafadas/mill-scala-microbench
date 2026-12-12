import microbench.*

/** In the empty package: discovery must skip it, since the harness cannot register it. */
@State(Scope.Thread)
class DefaultPackageBenchmark:
  @Benchmark def skipped(): Int = 1
