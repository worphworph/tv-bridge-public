"""Exact local file availability for the prewarmed TV Downloads and All Downloads lists."""
from pathlib import Path

def once(s,a,b):
    assert s.count(a)==1,(a[:120],s.count(a))
    return s.replace(a,b,1)

def files(s):
    s=once(s,'            Kind.FILE -> return File(filepath).exists()',
        '            Kind.FILE -> return File(filepath).isFile && File(filepath).canRead()')
    return once(s,'            Kind.MEDIA_STORE -> MediaStore.Downloads._ID','''            Kind.MEDIA_STORE -> return try {
                // Raw deletion (e.g. Termux) can leave a stale MediaStore row.
                // Open only the exact known URI; no content bytes read.
                context.contentResolver.openFileDescriptor(Uri.parse(filepath), "r")?.use { true } ?: false
            } catch (_: Exception) { false }''')

def shell(s):
    return once(s,'''        override val downloads get() = BridgeExternalDownloads.mergedRows(downloadsModel.downloads, bridgeExternal.rows)''',
        '''        override val downloads get() = BridgeExternalDownloads.mergedVerifiedRows(
            downloadsModel.downloads, bridgeExternal.presentation)''')

def apply(root):
    root=Path(root)
    app=root/'app/src/main/java/com/phlox/tvwebbrowser'
    for path,fn in ((app/'utils/DownloadFiles.kt',files),(app/'activity/main/TvShell.kt',shell)):
        path.write_text(fn(path.read_text()))
