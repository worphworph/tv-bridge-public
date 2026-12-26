#!/usr/bin/env python3
"""Build an offline manifest from checked-out, pinned public filter assets.
No remote include fetch; only files within the copied fixture tree.
"""
import json, re, shutil, sys
from pathlib import Path

ubo, pol, dst = map(Path, sys.argv[1:4])
thirdparty = Path(sys.argv[4]) if len(sys.argv)>4 else None
dst.mkdir(parents=True, exist_ok=True)
lists=[]
def source(id, directory, root):
    base=directory.resolve()
    assets={}
    def walk(name):
        if name in assets:return
        if not re.fullmatch(r"[A-Za-z0-9_.-]+(?:/[A-Za-z0-9_.-]+)*",name) or any(x in (".","..") for x in name.split("/")):
            raise ValueError("unsafe fixture include: "+name)
        path=(base/name).resolve()
        if not path.is_relative_to(base) or not path.is_file():
            raise ValueError("unavailable fixture asset: "+name)
        target=dst/id/name
        target.parent.mkdir(parents=True,exist_ok=True)
        shutil.copyfile(path,target)
        assets[name]=str(target.relative_to(dst))
        for line in path.read_text(encoding="utf-8-sig").splitlines():
            match=re.match(r"^\s*!#include\s+(\S+)\s*$",line)
            if match:walk(str(Path(name).parent/match[1]))
    walk(root)
    lists.append({"id":id,"root":root,"format":"standard","assets":assets})
for name in ("filters","privacy","unbreak","quick-fixes","badware"):
    source("ubo-"+name,ubo/"filters",name+".txt")
source("pol-0",pol/"polish-adblock-filters","adblock.txt")
# Exercise optional sources separately in the same offline fixture; do not enable them by default.
for name in ("annoyances-cookies","annoyances"):
    source("ubo-"+name,ubo/"filters",name+".txt")
core_lists=list(lists)
if thirdparty is not None:
    for name in ("easylist","easyprivacy","easylist-cookies","easylist-newsletters",
                 "easylist-notifications","easylist-social","easylist-annoyances"):
        source(name,thirdparty/"thirdparties",name+".txt")
# Fixture flags describe the currently planned limited native adapter, not full uBO.
# Keep both renderer profiles explicit and do not claim unsupported capabilities.
common={"env_mobile":True,"env_safari":False,"env_mv3":False,"ext_ubol":False,
        "ext_ublock":False,"ext_devbuild":False,"cap_html_filtering":False,
        "cap_user_stylesheet":False,"cap_ipaddress":False,"adguard":False}
for name,chromium in (("chromium",True),("gecko",False)):
    caps=dict(common,env_chromium=chromium,env_firefox=not chromium)
    (dst/(name+".json")).write_text(json.dumps({"capabilities":caps,"lists":core_lists}),encoding="utf-8")
    if thirdparty is not None:
        (dst/(name+"-expanded.json")).write_text(json.dumps({"capabilities":caps,"lists":lists}),encoding="utf-8")
print("Fixture roots:",len(lists),"assets:",sum(len(l["assets"]) for l in lists))
