"""Extend the inherited TV Bro public root bundle with two reviewed Sectigo TLS roots.
No disabled checks, user trust store, custom TrustManager, or runtime downloading.
Fingerprints verified against Mozilla bug 1840432 and Chromium's public root store.
"""
import hashlib
import ssl

ROOTS = {
    'sectigo_root_r46.pem': '7bb647a62aeeac88bf257aa522d01ffea395e0ab45c73f93f65654ec38f25a06',
    'sectigo_root_e46.pem': 'c90f26f0fb1b4018b22227519b5ca2b53e2ca5b3be5cf18efe1bef47380c5383',
}

def apply(root, here):
    res = root/'app/src/main/res'
    config = res/'xml/network_security_config.xml'
    body = config.read_text()
    anchor = '            <certificates src="@raw/isrg_root_x2" />'
    assert body.count(anchor) == 1
    raw = res/'raw'
    raw.mkdir(parents=True, exist_ok=True)
    for name, expected in ROOTS.items():
        pem=(here/name).read_text()
        der=ssl.PEM_cert_to_DER_cert(pem)
        if hashlib.sha256(der).hexdigest() != expected:
            raise ValueError('Unexpected or modified public root: '+name)
        (raw/name).write_bytes((here/name).read_bytes())
    body=body.replace(anchor, anchor+'\n'+
        '            <!-- Current public Sectigo TLS roots absent on legacy Android. -->\n'+
        '            <certificates src="@raw/sectigo_root_r46" />\n'+
        '            <certificates src="@raw/sectigo_root_e46" />', 1)
    config.write_text(body)
