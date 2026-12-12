package example

import org.openjdk.jmh.annotations.*
import org.openjdk.jmh.infra.Blackhole

@State(Scope.Thread)
@BenchmarkMode(Array(Mode.AverageTime))
class SumBenchmark:
  @Param(Array("8", "64"))
  var size: Int = 0

  var values: Array[Double] = Array.empty

  @Setup(Level.Trial)
  def setup(): Unit =
    val random = new scala.util.Random(42)
    values = Array.fill(size)(random.nextDouble())

  @Benchmark
  def sum(blackhole: Blackhole): Unit = blackhole.consume(values.sum)
