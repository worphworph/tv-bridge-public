"""Source-only regression using neutral fake hosts and the real transform."""
import unittest
import sys
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'android'/'v59'))
from favicon_guard import pool, extractor
class FaviconGuardTest(unittest.TestCase):
    def test_no_unattributed_engine_bitmap_can_reach_cache(self):
        src='''    suspend fun onEngineIcon(url: String, icon: Bitmap, onShown: () -> Unit = {}) {
        val engineIcon = scaleDown(icon)
        cache.put(host, Entry(engineIcon, provisional = true))
        store(host, engineIcon)
    }
    if (fileName != null && fileName.startsWith("site-v2-")) {}
    return "site-v2-" + digest
'''
        out=pool(src)
        self.assertNotIn('store(host, engineIcon)',out)
        self.assertNotIn('cache.put(host',out)
        self.assertIn('cache.get(host)?.bitmap ?: load(host, listOf(pageUrl))',out)
        self.assertIn('fileName == fileNameOf(host)',out)
        self.assertIn('"site-v3-"',out)
    def test_cross_host_document_redirect_is_rejected(self):
        out=extractor('        val pageURL = connection.url\n        val code =')
        self.assertIn('!pageURL.host.equals(url.host, ignoreCase = true)',out)
        self.assertIn('return ArrayList()',out)
if __name__=='__main__':unittest.main()
