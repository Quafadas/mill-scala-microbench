# mill-scala-microbench: implementation plan

A Mill 1.x plugin that does for Mill what `sbt-microbench` does for sbt. It runs JMH-annotated Scala 3 benchmarks on the JVM, Scala Native and Scala.js from one shared set of sources, using the Scala MicroBenchmark Harness (SMH).

- Harness: https://github.com/wojciechmazur/scala-microbench-harness, artifact `io.github.wojciechmazur::microbench:1.0.0`
- Reference implementation to port: `sbt-plugin/src/main/scala/microbench/sbtplugin/` in that repo (about 530 lines over 5 files). Read all five before starting. This plan describes their behaviour, so you rarely need to guess.
- First consumer: vecxt (`/Users/simon/Code/vecxt`). It currently has a JVM-only `benchmark` module built on `mill-contrib-jmh`.

**Done means:** one benchmark class in shared sources runs and reports results with one Mill command per platform. That covers JVM (upstream JMH), Native (release-full) and JS (fully optimised, under Node).

---

## 1. Background you need

### What SMH provides

| | JVM | Native | JS |
|---|---|---|---|
| Who measures | upstream JMH 1.37 (via `microbench.internal.JvmMain`) | SMH runtime, harness derived by macro | SMH runtime, harness derived by macro |
| Entry point we generate | none: the JMH generator plus a generated *inventory* object | `object BenchmarkMain { def main = microbench.run(args)(suite[A], suite[B], …) }` | same as Native |
| Forks | new JVMs (JMH) | new processes of the same executable | new Node processes |
| Profilers (`-prof`) | yes | no | no |

Command-line options are JMH's on every platform (`-wi`, `-i`, `-f`, `-rf json`, `-rff`, `-l`, `-p`, regex filter, …).

### Why a plugin is needed at all (and not just a hand-written main)

1. **Benchmark classes must be listed explicitly.** `suite[T]` is a macro, and Native and JS cannot enumerate classes at run time. Someone has to find the classes and generate the list. That is the plugin's main job.
2. **The generated main has to compile after the benchmark classes.** Without a cycle, that takes a second compilation step. In sbt this is a separate configuration; in Mill it is a **nested module** whose `moduleDeps` is the outer module.
3. **On the JVM, real JMH is wanted, not SMH's JVM fallback.** That keeps profilers working (e.g. `-prof gc`, `-prof async`). It means running JMH's bytecode generator, with SMH's `@Platforms` filtering, and compiling its Java output.
4. **Release settings.** Native must link with `releaseFull` and multithreading, and JS must use `fullLinkJS`. Otherwise SMH warns that results are not representative.

### Facts verified while planning

- `org.openjdk.jmh.annotations.Benchmark` on Native/JS is defined by SMH as a Scala `StaticAnnotation` (`interface/non-jvm/.../Benchmark.scala`). **It does not appear in JVM classfile annotation attributes.** On JS/Native, discovery therefore cannot use ASM or reflection. Use TASTy (section 4).
- The generated JVM inventory must be named exactly `microbench.generated.BenchmarkInventory` (`InventoryProvider.GeneratedName`). `JvmInventory.load` finds it by reflection on `BenchmarkInventory$`.
- A Scala.js benchmark started with plain `node <module>` relaunches itself under the SMH Node host (`runtime/js/.../NodeHostLauncher.scala`). So the plugin only has to link it and run `node`. It does **not** need to ship the `.mjs` host files the sbt plugin installs.
- SMH 1.0.0 is built against Scala Native **0.5.13**, and consumers must be on at least that version. vecxt is on 0.5.12 (`build.mill`, `CommonNative`) and must be bumped. Scala.js 1.22.0 already matches.
- Mill's `mill.contrib.jmh.JmhModule` (1.4.0-M3) hard-codes `org.openjdk.jmh.Main` and JMH's `JmhBytecodeGenerator`. Those are exactly the two things that need replacing, so **don't extend it.** Write the JVM trait from scratch; the logic is small.

---

## 2. Repository layout

```
mill-scala-microbench/
├── build.mill                 # Mill 1.4.0-M3 (match vecxt), JVM 21+
├── plugin/                    # the Mill plugin (published)
│   └── src/microbench/mill/
│       ├── MicrobenchModule.scala        # shared trait: version, deps, class list, codegen
│       ├── MicrobenchJvmModule.scala
│       ├── MicrobenchJsModule.scala
│       ├── MicrobenchNativeModule.scala
│       ├── GeneratedSources.scala        # source text for BenchmarkMain / BenchmarkInventory
│       └── Discovery.scala               # launches the discovery worker
├── discovery/                 # small Scala 3 program run in a subprocess: TASTy → class names
│   └── src/microbench/mill/discovery/Main.scala
├── example/                   # tiny cross-platform example project used by integration tests
└── itest/                     # Mill integration tests (mill testkit)
```

Published coordinates follow the convention vecxt already uses for Mill plugins (`io.github.quafadas:millSite_mill1_3.8`):
`io.github.quafadas:mill-scala-microbench_mill1_3:<version>`, plus `io.github.quafadas::mill-scala-microbench-discovery:<version>`. Confirm the organisation with Simon before the first publish.

**Licence:** SMH is GPLv2 with the Classpath Exception. Linking to it from generated code is fine. Do **not** copy the sbt plugin's source verbatim: re-implement it from the behaviour described here. Ask Simon which licence the plugin should carry (vecxt is Apache-2.0).

---

## 3. The traits (public API)

The user's build should look like this. Design the traits to make it work, and treat it as the acceptance shape:

```scala
// benchmark/package.mill in vecxt
package build.benchmark
import microbench.mill.*

object `package` extends Module:
  trait Shared extends PlatformScalaModule with MicrobenchModule:
    def scalaVersion = build.V.scalaVersion
    def microbenchVersion = "1.0.0"          // default provided

  object jvm extends Shared with MicrobenchJvmModule:
    def moduleDeps = Seq(build.vecxt.jvm)
    def forkArgs = super.forkArgs() ++ build.vecIncubatorFlag

  object js extends Shared with MicrobenchJsModule with build.CommonJS:
    def moduleDeps = Seq(build.vecxt.js)

  object native extends Shared with MicrobenchNativeModule with build.CommonNative:
    def moduleDeps = Seq(build.vecxt.native)
```

Commands (identical shape on every platform; everything after the command goes to the harness):

```
./mill benchmark.jvm.microbench    CrossSum -wi 3 -i 5 -f 1 -rf json -rff out.json
./mill benchmark.native.microbench CrossSum -wi 3 -i 5 -f 1
./mill benchmark.js.microbench     CrossSum -wi 3 -i 5 -f 1
./mill benchmark.jvm.microbench -l           # list
./mill benchmark.jvm.microbench CrossSum -prof gc   # JVM only
```

### 3.1 `MicrobenchModule` (shared, extends `ScalaModule`)

| Member | Behaviour |
|---|---|
| `def microbenchVersion: T[String] = "1.0.0"` | |
| `mvnDeps` | `super.mvnDeps() :+ mvn"io.github.wojciechmazur::microbench::${microbenchVersion()}"`. Use `::` so Mill picks the `_sjs1_`/`_native0.5_` suffix. |
| `def microbenchClasses: T[Seq[String]]` | Default: TASTy discovery over `compile().classes` (section 4). Users may override with a literal list, which is the escape hatch and also the Phase 1 implementation. |
| `def microbench(args: String*): Command[Unit]` | Abstract here, implemented per platform. |

Benchmark sources live in the outer module's normal `sources`. The outer module compiles them, and only the nested harness module compiles generated code.

### 3.2 `MicrobenchNativeModule` (extends `MicrobenchModule with ScalaNativeModule`)

- `object microbenchHarness extends ScalaNativeModule`:
  - `scalaVersion`, `scalaNativeVersion`: inherited from the outer module.
  - `moduleDeps = Seq(outer)`.
  - `generatedSources`: write `BenchmarkMain.scala` (section 5) into `Task.dest`.
  - `releaseMode = ReleaseMode.ReleaseFull`, `nativeMultithreading = Some(true)`. Keep the outer module's GC, LTO and compile/link options. Mill's ScalaNativeModule exposes these, so check exact names with `cellar get-external com.lihaoyi:mill-libs-scalanativelib_3:1.4.0-M3 mill.scalanativelib.ScalaNativeModule`.
  - `mainClass = Some("microbench.generated.BenchmarkMain")`.
- `microbench(args*)`: run `microbenchHarness.nativeLink()` and execute the resulting binary with `args`, inheriting stdio, cwd = `moduleDir` (or `Task.workspace`), **in a subprocess** via `os.proc(...).call(stdin = os.Inherit, stdout = os.Inherit, stderr = os.Inherit)`. Fail the task on a non-zero exit. SMH's forks re-exec this same binary, so stdio must be inherited and not captured.
- Warn (don't fail) if `scalaNativeVersion` < 0.5.13.

### 3.3 `MicrobenchJsModule` (extends `MicrobenchModule with ScalaJSModule`)

- `object microbenchHarness extends ScalaJSModule`:
  - `moduleDeps = Seq(outer)`, generated `BenchmarkMain.scala` as above.
  - `moduleKind = ModuleKind.ESModule` (matches sbt). Because of the ESM format Node needs a `.mjs` extension or a `package.json` with `"type":"module"`, so set `outputPatterns` to emit `main.mjs` (`OutputPatterns.fromJSFile("%s.mjs")`). Check what Mill 1.4.0-M3 exposes; alternatively write a `package.json` next to the output.
  - `scalaJSUseMainModuleInitializer`/`mainClass` set to the generated main.
- `microbench(args*)`: `microbenchHarness.fullLinkJS()` → find the single public module (fail clearly if there isn't exactly one) → run `node <module> <args>` with inherited stdio.
  - `def microbenchNode: T[String] = "node"` and `def microbenchNodeOptions: T[Seq[String]] = Nil`, inserted before the module path. If args contain `-gc true` and the options lack `--expose-gc`, add it. (The relauncher does this too, but adding it up front is harmless.)
- Wasm is out of scope for v1. Leave a `def microbenchWasm: T[Boolean] = false` hook only if it is trivial.

### 3.4 `MicrobenchJvmModule` (extends `MicrobenchModule`, a JVM `ScalaModule`)

Two nested modules plus one generator task:

1. `object microbenchInventory extends ScalaModule`
   - `moduleDeps = Seq(outer)`, `generatedSources` = `BenchmarkInventory.scala` (section 5).
2. `def microbenchGenerate: T[(PathRef, PathRef)]` (Java sources dir, resources dir)
   - Subprocess `mill.util.Jvm.callProcess` (or the 1.4 equivalent) with:
     - main class `microbench.internal.JvmGenerator`
     - classpath: `microbenchInventory.runClasspath()` (this includes outer classes and the `microbench` JVM artifact, which brings `jmh-core` and `jmh-generator-reflection`)
     - JVM options: the outer `forkArgs()` (vecxt needs `--add-modules jdk.incubator.vector` for classes to load)
     - args: `<outer compile().classes path> <dest/sources> <dest/resources>`
   - Wipe and recreate both directories on every run. Stale `BenchmarkList` entries are a real bug (the sbt plugin comments on this).
   - The generator reads only classes under the first argument. That must be the **outer** classes directory, not the inventory module's.
3. `object microbenchJmh extends JavaModule` (pure Java compile of the generated code)
   - `moduleDeps = Seq(microbenchInventory)`
   - `generatedSources = Seq(microbenchGenerate()._1)`
   - `resources = super.resources() ++ Seq(microbenchGenerate()._2)`. The JMH runner needs `META-INF/BenchmarkList` and `META-INF/CompilerHints`.
   - `forkArgs = outer.forkArgs()`
4. `microbench(args*)`: `microbenchJmh.runMain("microbench.internal.JvmMain", args*)`, or an explicit forked `Jvm` call with `microbenchJmh.runClasspath()` and `forkArgs`. **Must fork.** JMH's own forks start a new JVM from the parent's classpath and input JVM args, which is how `--add-modules` reaches the measured JVM. Verify that it does (section 7). If not, append `-jvmArgsAppend <forkArgs>` automatically when the user hasn't passed `-jvmArgs*`.

Optional extra (Phase 3): the sbt plugin adds `-rf html` / `-rf latex` on the JVM by having JMH write JSON to a temp file and rendering it with `microbench.internal.reporting.HtmlReport`. Port it only if cheap.

---

## 4. Discovery (`microbenchClasses` default)

**Rule (same as sbt):** concrete (not abstract, not trait), top-level classes **declared in this module's own sources** that declare or inherit a method annotated `org.openjdk.jmh.annotations.Benchmark`. Inherited means walking base classes, including bases from dependencies. Classes in the default package are skipped with a warning. Sort the result and drop duplicates.

**Mechanism: TASTy, because it works identically on all three platforms.**

- `discovery/` is a ~80-line Scala 3 program using `scala3-tasty-inspector`:
  - input: a list of `.tasty` files (everything under the outer `compile().classes`) plus the module's compile classpath
  - for each top-level class symbol: skip if `Flags.Abstract | Flags.Trait | Flags.Module`. Otherwise check `sym.methodMembers` (inherited included) for an annotation whose `tpe.typeSymbol.fullName == "org.openjdk.jmh.annotations.Benchmark"`
  - output: one fully-qualified name per line on stdout (or a JSON file in a dest dir)
- The plugin runs it in a **subprocess**. Its classpath is the discovery jar plus `scala3-tasty-inspector_3:<module scalaVersion>`, resolved with `defaultResolver().classpath(...)`. Using the module's own Scala version avoids "TASTy too new" errors (vecxt is on 3.9.0).
- Cache naturally: the task depends on `compile()` and `compileClasspath()`.

Rejected alternatives, recorded so they aren't retried:
- ASM/reflection over classfiles: works on the JVM only (see the StaticAnnotation fact above).
- Regex over sources: misses inherited `@Benchmark` methods and is fragile.
- Zinc analysis: Mill doesn't expose an `AnnotatedFingerprint`-style discovery API the way sbt's `Tests.discover` does. It might be possible, but it is tied to Mill internals.

---

## 5. Generated sources

Write files only when their contents change, so incremental compilation isn't invalidated.

Quote each name segment that isn't a plain identifier with backticks and prefix it with `_root_.`.

`BenchmarkMain.scala` (Native/JS harness module):

```scala
package microbench.generated

object BenchmarkMain {
  def main(args: Array[String]): Unit = microbench.run(args.toSeq)(
    microbench.suite[_root_.vecxt.benchmark.CrossSumBenchmark],
    // one line per discovered class
  )
}
```

Use the **public** `microbench.run`/`microbench.suite`, not the sbt plugin's `microbench.runtime.Main.run(…, buildInfo)`, because `runtime` is declared internal. According to SMH's compatibility doc, the public path detects build info (Native mode/GC/multithreading, Scala.js optimisation) by itself. Check the exact `run` signature in `interface/shared` (`run(args)(suites*)`, with `args: Seq[String]` or `String*`). With zero classes, generate a main that prints "no benchmarks found" and exits 1.

`BenchmarkInventory.scala` (JVM inventory module):

```scala
package microbench.generated

object BenchmarkInventory extends microbench.internal.InventoryProvider {
  def entries: Array[microbench.internal.InventoryEntry] =
    Seq[Array[microbench.internal.InventoryEntry]](
      microbench.internal.Inventory.of[_root_.vecxt.benchmark.CrossSumBenchmark],
    ).flatten.toArray
}
```

---

## 6. Phasing

Do them in this order; each phase ends with something runnable.

**Phase 1: end to end with an explicit class list (no discovery).**
`microbenchClasses` is abstract. Implement the three platform traits and the `example/` project. Get `example.{jvm,native,js}.microbench Example -wi 1 -i 2 -f 1` passing. Most of the risk is here: Native linking options, the JS ESM extension, and JMH resources on the JVM.

**Phase 2: TASTy discovery** as the default for `microbenchClasses`, with tests for inherited `@Benchmark`, abstract base classes skipped, the default package skipped, and `@Platforms` restricting a class to JVM (it must still compile everywhere, and must be skipped when it runs on other platforms).

**Phase 3: polish.** `-rf html/latex` on the JVM, the Native version warning, README, publish.

**Phase 4: vecxt integration** (section 8).

---

## 7. Testing

Use Mill's integration testkit (`mill.testkit.IntegrationTester`) against `example/`. Each test runs real Mill commands.

1. `-l` lists the expected benchmarks on each platform.
2. A short run (`-wi 1 -i 1 -f 1 -r 100ms -w 100ms`) exits 0 on each platform and writes a valid `-rf json` file whose `benchmark` names match.
3. **JVM fork JVM args:** a benchmark that reads `ManagementFactory.getRuntimeMXBean.getInputArguments` (or calls `Class.forName("jdk.incubator.vector.DoubleVector")`) inside the measured fork, run with `forkArgs` containing `--add-modules jdk.incubator.vector`. It must succeed with `-f 1`. This is the check vecxt cares about most.
4. Native output reports release-full mode and JS output reports full optimisation (SMH prints build info in its header and JSON). Neither should print the "not representative" warning.
5. Changing a benchmark source and rerunning picks the change up. Deleting a benchmark class removes it from `-l`, which catches stale-`BenchmarkList` regressions.
6. `@Platforms(Array(Platform.JVM))` class: listed on JVM, absent on Native/JS.

CI: GitHub Actions matrix on ubuntu + macOS. Native needs clang, and JS needs Node 20+.

---

## 8. vecxt integration (Phase 4, done in the vecxt repo on a branch)

1. Bump `CommonNative.scalaNativeVersion` from `0.5.12` to `0.5.13` in `build.mill`, then run `./mill vecxt.native.test` to confirm nothing regresses.
2. Add the plugin to the `//| mvnDeps:` header of `build.mill`. For local development, `./mill plugin.publishLocal` in this repo and use the local version. Check that Mill 1.4.0-M3's meta-build resolver reads `~/.ivy2/local`; if not, use a `//| repositories:` entry.
3. Restructure `benchmark/` as in section 3:
   - Move **all** existing files in `benchmark/src/` to `benchmark/src-jvm/`. Every one of them depends, directly or through `BLASBenchmark` in `Benchmark.scala`, on `jdk.incubator.vector` and/or netlib BLAS, so none can compile on JS/Native. They keep using `org.openjdk.jmh.*` imports unchanged.
   - Make the JVM module depend on `vecxt.jvm`, `vecxtensions.jvm` and `vecxt_re.jvm` as today, with `build.vecIncubatorFlag` in `forkArgs`.
   - Add **one new shared benchmark** `benchmark/src/CrossSumBenchmark.scala`: `@State(Scope.Thread)`, `@Param(Array("3","100","100000")) var len`, a `@Setup(Level.Trial)` that fills an `Array[Double]` from a seeded `scala.util.Random`, and `@Benchmark def sum(bh: Blackhole) = bh.consume(arr.sum)` using `vecxt.all.*`. That resolves to `sumSIMD` on JVM and a while loop on JS/Native, the same code path users get. Fields must not be `private` (SMH rejects private `@Param`s off-JVM). Use `import microbench.*`, or keep the `org.openjdk.jmh` imports, which resolve on all three platforms.
4. Replace the `justfile` `benchmark` / `benchmarkOnly` recipes with the new commands, and update the comment at the top of `benchmark/package.mill`.
5. Acceptance (the deliverable Simon asked for):
   ```
   ./mill benchmark.jvm.microbench    CrossSum -wi 3 -i 5 -f 1 -rf json -rff jvm.json
   ./mill benchmark.native.microbench CrossSum -wi 3 -i 5 -f 1 -rf json -rff native.json
   ./mill benchmark.js.microbench     CrossSum -wi 3 -i 5 -f 1 -rf json -rff js.json
   ```
   All three exit 0. Report the three result tables side by side in the PR description.
6. Also confirm one existing JVM-only benchmark still runs through the new path, for example `./mill benchmark.jvm.microbench SumBenchmark -f 1 -wi 1 -i 1`. This replaces `benchmark.runJmh`, so nothing should be lost.
7. `./mill mill.scalalib.scalafmt.ScalafmtModule/` before committing (CI enforces formatting).

---

## 9. Open questions for Simon (ask, don't guess)

1. Publishing organisation and licence for the plugin (section 2). SP - Have a look at `millSite` which is already under `io.github.quafadas` and Apache-2.0. The plugin can be published via the same mechanism, using the same secrets, which I can copy into CI once the job is appropriately setup.
2. Should the JVM also offer SMH's own JVM harness (`microbench.run` on the JVM, no JMH) as a second command, for an apples-to-apples comparison with Native/JS? Not in scope unless asked. - SP - Yes. Remove JMH, we should be able to run the benchmarks, for all three platforms from this one plugin.
3. Keep `mill-contrib-jmh` in vecxt's build header after migration, or remove it? SP -  No. Remove it. This plugin is a replacement for `mill-contrib-jmh` and should be used instead.

## 10. Risks / things most likely to bite

- **Mill 1.4.0-M3 is a milestone**, so API names in this plan (`releaseMode`, `nativeMultithreading`, `outputPatterns`, `Jvm.callProcess`, `defaultResolver`) may have shifted. Check each with `cellar get-external com.lihaoyi:<artifact>_3:1.4.0-M3 <FQN>` before writing against it. SP - use mill 1.4.1
- **Nested modules inside traits:** these are fine in Mill (same pattern as `object test`). Make sure they inherit `scalaVersion`, `scalaJSVersion`, `scalaNativeVersion` and the linker/native config from the outer module, not defaults.
- **JS ESM extension:** if Node treats `main.js` as CommonJS, the run fails with a syntax error on `import`.
- **JMH resources:** if `META-INF/BenchmarkList` isn't on the runtime classpath, JMH reports "No benchmarks to run" rather than erroring. The integration test should assert names, not just the exit code.
- **TASTy inspector version** must be ≥ the compiler that produced the TASTy. Always resolve it at the module's `scalaVersion`.
