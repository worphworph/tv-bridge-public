"""Add the reviewed legacy Android public TLS compatibility supplement.

Source: Chromium Chrome Root Store v46 + Termux public CA intersection, only
roots absent in Android, no additional Chromium constraints. Never import the
user store, unreviewed roots, or intermediate/leaf certificates.
"""
import hashlib
import json
import re
import ssl

MANIFEST_SHA256 = "6425aee2fab6099d96a2d8c9fa2f02d429b8cfc3b2f9c2468b07ff8c8166a035"

def apply(root, here):
    res = root/'app/src/main/res'
    manifest=(here/'public_tls_roots_compat.json').read_bytes()
    assert hashlib.sha256(manifest).hexdigest() == MANIFEST_SHA256
    expected=[x['sha256'] for x in json.loads(manifest)['anchors']]
    bundle=(here/'public_tls_roots_compat.pem').read_text()
    blocks=re.findall(r'-----BEGIN CERTIFICATE-----[\s\S]*?-----END CERTIFICATE-----',bundle)
    actual=[hashlib.sha256(ssl.PEM_cert_to_DER_cert(p)).hexdigest() for p in blocks]
    assert len(actual)==26 and len(set(actual))==26 and actual == expected
    raw=res/'raw'
    raw.mkdir(parents=True,exist_ok=True)
    (raw/'public_tls_roots_compat.pem').write_text(bundle)
    p=res/'xml/network_security_config.xml'
    s=p.read_text()
    marker='            <certificates src="@raw/sectigo_root_e46" />'
    assert s.count(marker)==1
    p.write_text(s.replace(marker,marker+'\n            <certificates src="@raw/public_tls_roots_compat" />',1))
