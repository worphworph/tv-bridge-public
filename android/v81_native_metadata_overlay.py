"""Native metadata-only fallback for the already displayed mixed-content FILE."""
from pathlib import Path
import shutil
def apply(root, here):
    pkg=Path(root)/'app/src/main/java/com/phlox/tvwebbrowser/activity/main'
    for filename in ('BridgeNativeMetadata.kt','BridgeNativeMetadataCoordinator.kt'):
        shutil.copyfile(Path(here)/filename,pkg/filename)
    tests=Path(root)/'app/src/test/java/com/phlox/tvwebbrowser/activity/main'
    shutil.copyfile(Path(here)/'BridgeNativeMetadataTest.kt',tests/'BridgeNativeMetadataTest.kt')
