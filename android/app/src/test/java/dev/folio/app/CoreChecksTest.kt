package dev.folio.app
import dev.folio.checks.CoreChecks
import org.junit.Test
class CoreChecksTest { @Test fun originalManifestAndLoopbackServer() = CoreChecks.runAll() }
