"""Launch randomized process blocks after checking inputs. Default is a dry plan."""
from datetime import datetime, timezone
from pathlib import Path
import csv, json, platform, random, shutil, subprocess, sys
from verify import IDS, CP, verify, SIZES, ROOT, inputs
from generate import SEED, digest

def plan(mode):
    r = random.Random(SEED+99)
    if mode=="sequential":
        # Counterbalance process order: three blocks in one direction, two in the other.
        orders=[("J2","C6"),("C6","J2"),("J2","C6"),("C6","J2"),("J2","C6")]
        r.shuffle(orders)
        for block,order in enumerate(orders,1):
            for layout in order:
                yield block,layout,SIZES[-1]
        return
    for block in range(1, 6 if mode=="full" else 2):
        jobs = [(layout,n) for layout in IDS for n in
                (SIZES if mode=="full" else [SIZES[-1]])]
        r.shuffle(jobs)
        for layout,n in jobs:
            yield block,layout,n

def command(layout,n,base):
    if layout.startswith("J"):
        return ["java","-cp",CP,"org.openjdk.jmh.Main","^lab.Scan.scan$",
                "-p","layout="+layout,"-p","input="+str(n),"-f","1","-t","1",
                "-wi","3","-w","1s","-i","5","-r","1s","-bm","avgt","-tu","ns",
                "-foe","true","-rf","json","-rff",str(base)+".json",
                "-jvmArgs","-Xms1g -Xmx1g -XX:+UseG1GC -Xlog:gc:file="+str(base)+".gc"]
    return ["build/scan","run",layout,str(n),"3","5","1000"]

def main(mode):
    if mode not in ("plan","pilot","full","sequential"):
        sys.exit("Choose plan, pilot, full, or sequential")
    jobs=list(plan("full" if mode=="plan" else mode))
    if mode=="plan":
        inputs()
        for block,layout,n in jobs:
            print(block,layout,n)
        return
    verify()
    stamp=datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
    out=Path("runs")/(stamp+"-"+mode)
    out.mkdir(parents=True,exist_ok=False)
    for f in ("checks/manifest.json","build/layout.txt","build/validation.csv","build.sh"):
        shutil.copy2(f,out)
    env={"mode":mode,"platform":platform.platform(),"python":sys.version,"jobs":jobs,
         "source_checksums":{str(p):digest(p) for pat in
         ("java/lab/*.java","cpp/*.cpp","cpp/*.hpp","scripts/*.py","build/scan","build.sh")
         for p in Path(".").glob(pat)}}
    for key,cmd in [("jdk",["java","-version"]),("compiler",["clang++","--version"])]:
        env[key]=subprocess.check_output(cmd,stderr=subprocess.STDOUT,text=True)
    (out/"settings.json").write_text(json.dumps(env,indent=2)+"\n")
    with (out/"intervals.csv").open("w",newline="") as f:
        writer=csv.writer(f)
        writer.writerow(("block","layout","n","interval","ns_per_scan","rows_per_s"))
        for block,layout,n in jobs:
            base=out/f"b{block}-{layout}-{n}"
            cmd=command(layout,n,base)
            print(base,flush=True)
            Path(str(base)+".cmd.json").write_text(json.dumps(cmd)+"\n")
            with Path(str(base)+".log").open("w") as log:
                subprocess.run(cmd,stdout=log,stderr=subprocess.STDOUT,check=True)
            if layout.startswith("J"):
                [entry]=json.loads(Path(str(base)+".json").read_text())
                m=entry["primaryMetric"]
                if m["scoreUnit"]!="ns/op" or entry["params"]!={"layout":layout,"input":str(n)}:
                    raise ValueError(entry)
                [values]=m["rawData"]
            else:
                with Path(str(base)+".log").open() as raw:
                    values=[float(x["ns_per_scan"]) for x in csv.DictReader(raw)
                            if x["phase"]=="measure"]
            if len(values)!=5 or not all(0<v<float("inf") for v in values):
                raise ValueError(values)
            for k,v in enumerate(values,1):
                writer.writerow((block,layout,n,k,v,1e9*n/v))
            f.flush()
    (out/"COMPLETE").write_text("All scheduled intervals saved.\n")

if __name__=="__main__":
    main(sys.argv[1] if len(sys.argv)>1 else "plan")
