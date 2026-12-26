import pathlib
import unittest
ROOT=pathlib.Path(__file__).resolve().parents[1]

class RecoverySourceContract(unittest.TestCase):
    def test_journal_precedes_publication_and_ack_cleanup(self):
        s=(ROOT/'android/BridgeFiles.kt').read_text()
        receive=s[s.index('suspend fun receive('):s.index('suspend fun exportFile(')]
        self.assertLess(receive.index('journalWrite(requireNotNull(journal), "pending")'),receive.index('report(count, commit = true)'))
        self.assertLess(receive.index('journalWrite(requireNotNull(journal), "prepared")'),receive.index('report(count, commit = true)'))
        self.assertLess(receive.index('report(count, commit = true)'),receive.index('put(MediaStore.MediaColumns.IS_PENDING, 0)'))
        self.assertLess(receive.index('put(MediaStore.MediaColumns.IS_PENDING, 0)'),receive.index('journalWrite(requireNotNull(journal), "published")'))
        self.assertLess(receive.index('bridgeInsertIfAbsent(row)'),receive.index('journalWrite(requireNotNull(journal), "registered")'))
        self.assertIn('!published && (journal == null || journal?.optString("stage") == "pending")', receive)
        session=(ROOT/'android/BridgeSession.kt').read_text()
        ack=session[session.index('private suspend fun flushAck'):session.index('private suspend fun acknowledge')]
        self.assertLess(ack.index('request(cfg, "/device/ack"'),ack.index('forgetVerifiedReceipt'))
        self.assertIn('put("protocol", 15).put("publication_recovery", true)',session)
        self.assertNotIn('recoverPublication(',session)

    def test_recovery_is_exact_bounded_and_no_automatic_device_effect(self):
        files=(ROOT/'android/BridgeFiles.kt').read_text()
        recovery=files[files.index('suspend fun recoverPublication'):files.index('suspend fun receive(')]
        for proof in ('OWNER_PACKAGE_NAME','IS_PENDING','readSize != size','hex(digest.digest()) != hash','bridgeInsertIfAbsent(candidate)'):
            self.assertIn(proof,recovery)
        self.assertNotIn('resolver.delete', recovery)
        self.assertNotIn('showInstaller', recovery)
        self.assertIn('stream.fd.sync()',files)
        self.assertIn('context.noBackupFilesDir',files)
        overlay=(ROOT/'android/apply_patch.py').read_text()
        self.assertIn('@Transaction\n    suspend fun bridgeInsertIfAbsent',overlay)
