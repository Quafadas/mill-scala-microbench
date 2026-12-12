Experimental implementation of a scala microbenchmark harness for Mill, supporting JVM, Scala Native and Scala.js. The harness is a replacement for `mill-contrib-jmh`, and is intended to be used in conjunction with the [Scala Microbenchmarks](https://github.com/wojciechmazur/scala-microbench-harness).


- Code is expected to be tested using mill's integration tests / unit tests.
- Publishing is expected to be done out of CI.
- CI should also run formatting, linting via scalafix, and tests for the mill plugin.