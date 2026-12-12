package microbench.mill.discovery

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Paths

import scala.collection.mutable
import scala.jdk.CollectionConverters.*
import scala.quoted.Quotes
import scala.tasty.inspector.Inspector
import scala.tasty.inspector.Tasty
import scala.tasty.inspector.TastyInspector

/** Lists the benchmark classes of one compilation from its TASTy files.
  *
  * A benchmark class is a concrete, top-level class that declares or inherits a method annotated with
  * `org.openjdk.jmh.annotations.Benchmark`. TASTy is read rather than class files because, on Scala Native and
  * Scala.js, that annotation is a Scala `StaticAnnotation` and leaves no trace in the bytecode.
  *
  * Usage: `Main <output file> <classes directory> <classpath file>`. The classpath file lists one entry per line. The
  * output file receives one fully-qualified class name per line, sorted. Classes in the empty package are skipped with
  * a warning on standard error, since the harness cannot run them.
  */
object Main:

  val BenchmarkAnnotation = "org.openjdk.jmh.annotations.Benchmark"

  def main(args: Array[String]): Unit =
    if args.length != 3 then
      System.err.println("usage: Main <output file> <classes directory> <classpath file>")
      sys.exit(2)
    end if
    val output = Paths.get(args(0))
    val classes = Paths.get(args(1))
    val classpath = Files.readAllLines(Paths.get(args(2)), StandardCharsets.UTF_8).asScala.toList.filter(_.nonEmpty)

    val tastyFiles =
      if !Files.isDirectory(classes) then Nil
      else
        val stream = Files.walk(classes)
        try stream.iterator.asScala.filter(_.toString.endsWith(".tasty")).map(_.toString).toList.sorted
        finally stream.close()
        end try

    val collector = new Collector
    val ok =
      tastyFiles.isEmpty || TastyInspector.inspectAllTastyFiles(tastyFiles, Nil, classes.toString :: classpath)(
        collector
      )
    if !ok then
      System.err.println("microbench discovery: the TASTy inspector reported errors")
      sys.exit(1)
    end if

    collector.skipped.foreach { name =>
      System.err.println(s"microbench discovery: skipping $name, benchmark classes need a named package")
    }
    Files.createDirectories(output.toAbsolutePath.getParent)
    Files.write(output, collector.found.toList.asJava, StandardCharsets.UTF_8)
  end main

  private final class Collector extends Inspector:
    val found = mutable.SortedSet.empty[String]
    val skipped = mutable.SortedSet.empty[String]

    def inspect(using quotes: Quotes)(tastys: List[Tasty[quotes.type]]): Unit =
      import quotes.reflect.*

      def isBenchmarkMethod(method: Symbol): Boolean =
        method.annotations.exists(_.tpe.typeSymbol.fullName == BenchmarkAnnotation)

      def consider(cls: Symbol): Unit =
        val flags = cls.flags
        val concrete = !flags.is(Flags.Module) && !flags.is(Flags.Trait) && !flags.is(Flags.Abstract)
        if concrete && cls.methodMembers.exists(isBenchmarkMethod) then
          if cls.owner.fullName == "<empty>" then skipped += cls.name
          else found += cls.fullName
        end if
      end consider

      def visit(tree: Tree): Unit = tree match
        case PackageClause(_, statements) => statements.foreach(visit)
        case cls: ClassDef                => consider(cls.symbol)
        case _                            => ()

      tastys.foreach(tasty => visit(tasty.ast))
    end inspect
  end Collector
end Main
