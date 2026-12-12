package example

import microbench.*

/** Loads jdk.incubator.vector inside the measured fork: passes only if forkArgs reach SMH's forks. */
@State(Scope.Thread)
class VectorBenchmark:
  @Benchmark def species(): Int =
    Class.forName("jdk.incubator.vector.DoubleVector").getName.length
