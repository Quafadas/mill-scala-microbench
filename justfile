# Format sources and apply scalafix rules.
fmt:
  ./mill mill.scalalib.scalafmt.ScalafmtModule/reformatAll __.sources
  ./mill __.fix

# What CI checks.
lint:
  ./mill mill.scalalib.scalafmt.ScalafmtModule/checkFormatAll __.sources
  ./mill __.fix --check

test:
  ./mill plugin.test

# Real Mill builds of itest/resources/example on JVM, Scala.js and Scala Native (about a minute).
itest:
  ./mill itest

# Publish the plugin to ~/.ivy2/local, for trying it in another build.
publishLocal:
  ./mill plugin.publishLocal

setupIde:
  ./mill mill.bsp.BSP/install
