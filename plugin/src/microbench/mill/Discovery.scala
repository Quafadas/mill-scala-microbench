package microbench.mill

import mill.api.TaskCtx

/** Runs the discovery program (embedded in this plugin's jar) in a subprocess. */
private[mill] object Discovery:

  private val Resource = "/microbench/mill/discovery.jar"
  private val MainClass = "microbench.mill.discovery.Main"

  /** Fully-qualified names of the benchmark classes compiled into `classes`.
    *
    * @param inspectorClasspath
    *   `scala3-tasty-inspector` and its dependencies, at the Scala version that produced the TASTy
    * @param compileClasspath
    *   the module's compile classpath, needed to see benchmark methods inherited from dependencies
    */
  def run(
      classes: os.Path,
      inspectorClasspath: Seq[os.Path],
      compileClasspath: Seq[os.Path],
      javaHome: Option[os.Path]
  )(using ctx: TaskCtx): Seq[String] =
    val dest = ctx.dest
    val jar = dest / "discovery.jar"
    val stream = Option(getClass.getResourceAsStream(Resource)).getOrElse {
      throw new IllegalStateException(s"$Resource is missing from the mill-scala-microbench jar")
    }
    try os.write.over(jar, stream)
    finally stream.close()
    end try

    val classpathFile = dest / "classpath.txt"
    os.write.over(classpathFile, compileClasspath.map(_.toString).mkString("\n"))
    val output = dest / "classes.txt"

    val result = mill.util.Jvm.callProcess(
      mainClass = MainClass,
      mainArgs = Seq(output.toString, classes.toString, classpathFile.toString),
      javaHome = javaHome,
      classPath = jar +: inspectorClasspath,
      cwd = dest,
      stdout = os.Pipe,
      stderr = os.Pipe,
      mergeErrIntoOut = true,
      check = false
    )
    val log = result.out.text().linesIterator.filter(_.nonEmpty).toSeq
    if result.exitCode != 0 then
      log.foreach(ctx.log.error(_))
      throw new IllegalStateException(s"microbench discovery failed with exit code ${result.exitCode}")
    end if
    log.foreach(ctx.log.warn(_))
    os.read.lines(output).filter(_.nonEmpty).distinct.sorted
  end run

end Discovery
