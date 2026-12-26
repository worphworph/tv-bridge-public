"""Validate a retained private build artifact; never compile or re-sign."""
import hashlib, re, shutil, stat, sys, zipfile
from pathlib import Path
def source_version(path):
    s=Path(path).read_text()
    names=re.findall(r"""versionName = "([0-9]+\.[0-9]+\.[0-9]+-tvbridge\.[0-9]+)" """.strip(),s)
    # Exact replacement literals in the source overlay, not the upstream version.
    codes=re.findall(r"""'versionCode = ([0-9]+)'\)""",s)
    if len(names)!=1 or len(codes)!=1: raise SystemExit("Cannot verify source version")
    return names[0],int(codes[0])
def extract(archive,source):
    source_version(source)
    root=Path("candidate")
    if root.exists(): raise SystemExit("Candidate directory already exists")
    root.mkdir(mode=0o700)
    with zipfile.ZipFile(archive) as z:
        infos=z.infolist()
        names=[i.filename for i in infos]
        apks=[i for i in infos if re.fullmatch(r"[A-Za-z0-9._-]+arm64-v8a[A-Za-z0-9._-]*\.apk",i.filename)]
        if len(infos)>12 or len(set(names))!=len(names) or len(apks)!=1 or 'SHA256SUMS' not in names:
            raise SystemExit("Unexpected artifact entries")
        if any(not re.fullmatch(r"[A-Za-z0-9._-]+",i.filename) or i.is_dir() or stat.S_ISLNK(i.external_attr>>16) for i in infos):
            raise SystemExit("Unsafe artifact path")
        apk=apks[0]
        if not 0<apk.file_size<=512*1024*1024 or z.getinfo('SHA256SUMS').file_size>8192:
            raise SystemExit("Unexpected artifact size")
        sums=z.read('SHA256SUMS').decode('ascii').splitlines()
        if len(sums)!=1: raise SystemExit("Unexpected checksum list")
        m=re.fullmatch(r"([a-f0-9]{64}) [ *]([A-Za-z0-9._-]+\.apk)",sums[0])
        if not m or m.group(2)!=apk.filename: raise SystemExit("Checksum file mismatch")
        target=root/apk.filename
        with z.open(apk) as src,target.open('xb') as dst:
            shutil.copyfileobj(src,dst,1024*1024)
        with target.open('rb') as f: actual=hashlib.file_digest(f,'sha256').hexdigest()
        if target.stat().st_size!=apk.file_size or actual!=m.group(1): raise SystemExit("APK digest mismatch")
        print("Verified retained artifact digest and size")
def badging(path,source):
    version,code=source_version(source)
    s=Path(path).read_text()
    m=re.search(r"^package: name='([^']+)' versionCode='([0-9]+)' versionName='([^']+)'",s,re.M)
    if not m or m.group(1)!="org.tvbridge.browser.gecko.dev" or int(m.group(2))!=code or m.group(3)!=version:
        raise SystemExit("APK application or source version mismatch")
    if not re.search(r"^native-code:.*'arm64-v8a'",s,re.M): raise SystemExit("APK ABI mismatch")
    print("Application ID, source version and ARM64 verified")
if __name__=='__main__':
    if len(sys.argv)==4 and sys.argv[1]=='--verify-badging': badging(sys.argv[2],sys.argv[3])
    elif len(sys.argv)==3: extract(sys.argv[1],sys.argv[2])
    else: raise SystemExit("Expected ZIP/source or --verify-badging metadata/source")
