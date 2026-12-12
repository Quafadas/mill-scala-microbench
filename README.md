# mill-scala-microbench

A Mill 1.x plugin that runs JMH-annotated Scala 3 benchmarks on the **JVM**, **Scala Native** and **Scala.js** from
one set of sources. Measurement is done by the
[Scala MicroBenchmark Harness](https://github.com/wojciechmazur/scala-microbench-harness) (SMH) on all three
platforms. It replaces `mill-contrib-jmh`.

## Setup

```scala
//| mvnDeps:
//| - io.github.quafadas::mill-scala-microbench::<version>
package build

import mill.*, scalalib.*, scalajslib.*, scalanativelib.*
import microbench.mill.*

object benchmark extends Module:
  trait Shared extends PlatformScalaModule with MicrobenchModule:
    def scalaVersion = "3.9.0"

  object jvm extends Shared with MicrobenchJvmModule:
    def forkArgs = super.forkArgs() ++ Seq("--add-modules", "jdk.incubator.vector")

  object js extends Shared with MicrobenchJsModule:
    def scalaJSVersion = "1.22.0"

  object native extends Shared with MicrobenchNativeModule:
    def scalaNativeVersion = "0.5.13" // SMH needs 0.5.13 or newer
```

Benchmarks shared by every platform go in `benchmark/src/`. Platform-specific ones go in `benchmark/src-jvm/`,
`src-js/` or `src-native/`. If you override `mvnDeps`, call `super.mvnDeps()`, which adds the `microbench` library.

## Write benchmarks

Write them with the usual JMH annotations. Both `import microbench.*` and `import org.openjdk.jmh.annotations.*`
work on every platform:

```scala
package bench

import microbench.*

@State(Scope.Thread)
@BenchmarkMode(Array(Mode.AverageTime))
class SumBenchmark:
  @Param(Array("8", "1024")) var size: Int = 0 // not private: SMH rejects private @Params off the JVM
  var values: Array[Double] = Array.empty

  @Setup(Level.Trial) def setup(): Unit = values = Array.fill(size)(1.0)

  @Benchmark def sum(bh: Blackhole): Unit = bh.consume(values.sum)
```

`@Platforms(Array(Platform.JVM))` limits a class or method to some platforms. The code must still compile
everywhere; on the other platforms the benchmark is reported as skipped.

## Run

Every argument after the command goes to the harness and takes JMH's options:

```
./mill benchmark.jvm.microbench    -l
./mill benchmark.jvm.microbench    Sum -wi 3 -i 5 -f 1 -rf json -rff jvm.json
./mill benchmark.native.microbench Sum -wi 3 -i 5 -f 1 -rf json -rff native.json
./mill benchmark.js.microbench     Sum -wi 3 -i 5 -f 1 -rf json -rff js.json
```

Relative paths such as `-rff` resolve against the workspace root (`microbenchWorkingDir`). Result formats are
`text`, `csv`, `scsv`, `json`, `latex` and `html`. `microbench` is an exclusive command: no other Mill task runs
alongside the measurement.

## Configuration

| Member | Default | |
| --- | --- | --- |
| `microbenchVersion` | `1.0.1` | version of `io.github.wojciechmazur::microbench` |
| `microbenchClasses` | discovered | benchmark classes to register; override with a literal `Seq` to choose them yourself |
| `microbenchWorkingDir` | `forkWorkingDir()` | working directory of the benchmark process |
| `microbenchReleaseMode` (Native) | `ReleaseFull` | release mode of the benchmark executable |
| `microbenchNode` (JS) | `node` | Node.js executable |
| `microbenchNodeOptions` (JS) | none | options placed before the module path; `--expose-gc` is added for `-gc true` |

- **JVM:** the harness runs in a forked JVM with the module's `forkArgs`, `forkEnv` and `javaHome`. SMH starts its
  measurement forks with the same JVM options. Use `-jvmArgs`, `-jvmArgsAppend` and `-jvmArgsPrepend` for more.
- **Native:** the executable is linked with `releaseFull` and multithreading. GC, LTO, target, clang and the compile
  and link options come from the module.
- **JS:** the module is linked with `fullLinkJS` as an ES module (`main.mjs`) and run with `node`. SMH runs its forks
  under its own Node.js host.

## How it works

1. **Discovery.** `microbenchClasses` reads the module's TASTy, using the TASTy inspector at the module's Scala
   version, in a subprocess. A benchmark class is a concrete, top-level class in a named package that declares or
   inherits a `@Benchmark` method. Abstract classes and traits are skipped, and so are classes in the empty package,
   with a warning. TASTy is used, rather than class files, because off the JVM `@Benchmark` is a Scala
   `StaticAnnotation` and leaves nothing in the bytecode. Benchmarks written in Java are not discovered.
2. **Harness.** A nested `microbenchHarness` module depends on the benchmark module. It compiles a generated
   `microbench.generated.BenchmarkMain`, which calls `microbench.run(args)(suite[A], suite[B], …)`. `suite[T]` is a
   macro that derives each class's harness at compile time.
3. **Run.** `microbench` links or packages the harness and runs it in a subprocess, with stdio inherited.

### Differences from `mill-contrib-jmh`

The JVM uses SMH's harness, not upstream JMH, so the numbers are comparable with Native and JS. JMH profilers
(`-prof gc`, `-prof async`) are therefore not available. The SMH
[compatibility notes](https://github.com/wojciechmazur/scala-microbench-harness/blob/main/docs/compatibility.md)
list the other differences.

## Developing

```
./mill plugin.test         # unit tests
./mill itest               # integration tests: real Mill builds of itest/resources/example on all three platforms
./mill plugin.publishLocal # publishes to ~/.ivy2/local for trying in another build
just fmt                   # scalafmt + scalafix
```

| Path | |
| --- | --- |
| `plugin/` | the published plugin: `MicrobenchModule` and one trait per platform |
| `discovery/` | the TASTy discovery program. It is built with Scala 3.3 LTS, embedded in the plugin jar, and run on the consumer's Scala version |
| `itest/` | integration tests and the example project they build (`itest/resources/example`) |

Tags `v*` publish to Maven Central from CI.

## Licence

Apache-2.0. SMH is GPLv2 with the Classpath Exception; this plugin only generates code that links to it.
