"""No timing. Compare all layouts against the frozen inputs and Python oracle."""
import csv, json, os, subprocess
from pathlib import Path
from generate import ROOT, DATA, digest, SIZES
os.chdir(ROOT)
CP = Path("build/cp").read_text().strip()
JVM = ["java","-Xms1g","-Xmx1g","-XX:+UseG1GC","-cp",CP]
IDS = ["J1","J2","J3","C1","C2","C3","C4","C5","C6"]

def inputs():
    fixed = json.loads(Path("checks/manifest.json").read_text())
    if json.loads((DATA/"manifest.json").read_text()) != fixed:
        raise ValueError("manifest changed")
    for name,d in fixed["files"].items():
        if digest(DATA/(name+".bin")) != d["sha256"]:
            raise ValueError("dataset changed: " + name)
    return fixed["files"]

def verify():
    files = inputs()
    result = {}
    for cmd in (JVM+["lab.Scan"],["build/scan","verify"]):
        lines = subprocess.check_output(cmd + list(files),text=True).splitlines()
        for layout,name,n,total in csv.reader(lines):
            info=files[name]
            if (layout,name) in result or (int(n),int(total)) != (info["n"],info["cents"]):
                raise ValueError((layout,name,n,total,info))
            result[layout,name]=(n,total)
    if set(result) != {(l,k) for k in files for l in IDS}:
        raise ValueError("incomplete or unexpected set of results")
    with open("build/validation.csv","w",newline="") as f:
        out=csv.writer(f,lineterminator="\n")
        out.writerow(["layout","dataset","rows","actual_cents","expected_cents","sha256"])
        for name,info in files.items():
            for layout in IDS:
                out.writerow([layout,name,*result[layout,name],info["cents"],info["sha256"]])
            print(name,"PASS",len(IDS),"layouts",info["cents"],"cents")
    print(len(result),"layout/dataset checks passed, including",len(SIZES)*len(IDS),"study cases")
    layouts = subprocess.check_output(JVM+["-javaagent:build/layout.jar","lab.Layout"],text=True)
    layouts += subprocess.check_output(["build/scan","layout"],text=True)
    print(layouts,end="")
    Path("build/layout.txt").write_text(layouts)
if __name__=="__main__":
    verify()
