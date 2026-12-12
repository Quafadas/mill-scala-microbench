package example

import microbench.*

/** Abstract: not a benchmark itself, but its subclass inherits `run`. */
@State(Scope.Thread)
abstract class AbstractBase:
  @Benchmark def run(): Int = 41 + answer
  def answer: Int

class InheritedBenchmark extends AbstractBase:
  def answer: Int = 1
