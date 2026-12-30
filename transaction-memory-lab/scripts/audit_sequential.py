"""Audit J2/C6 timing files and compute per-process medians and paired reductions."""
import argparse,csv,json,math,statistics as stats
from pathlib import Path

def read_csv(path):
    with path.open() as f: return list(csv.DictReader(f))

def audit(folder):
    folder=Path(folder)
    config=json.loads((folder/"settings.json").read_text())
    assert (folder/"COMPLETE").exists() and config["mode"]=="sequential"
    manifest=json.loads((folder/"manifest.json").read_text())["files"]["5000000"]
    checks=read_csv(folder/"validation.csv")
    assert len(checks)==81 and all(r["actual_cents"]==r["expected_cents"] for r in checks)
    data=read_csv(folder/"intervals.csv")
    assert len(data)==50
    processes=[]
    for b,l,n in config["jobs"]:
        assert n==5000000 and l in ("J2","C6")
        base=folder/f"b{b}-{l}-{n}"
        group=[r for r in data if int(r["block"])==b and r["layout"]==l]
        assert [int(r["interval"]) for r in group]==[1,2,3,4,5]
        vals=[float(r["ns_per_scan"]) for r in group]
        assert all(math.isfinite(v) and v>0 for v in vals)
        if l=="J2":
            [j]=json.loads(base.with_suffix(".json").read_text())
            assert j["params"]=={"input":str(n),"layout":l}
            assert j["primaryMetric"]["scoreUnit"]=="ns/op"
            [raw]=j["primaryMetric"]["rawData"]
        else:
            rows=read_csv(base.with_suffix(".log"))
            assert [r["phase"] for r in rows]==["warmup"]*3+["measure"]*5
            assert all(int(r["cents"])==manifest["cents"] for r in rows)
            raw=[float(r["ns_per_scan"]) for r in rows if r["phase"]=="measure"]
            assert all(math.isclose(float(r["ns_per_scan"]),int(r["elapsed_ns"])/int(r["scans"]),rel_tol=1e-10) for r in rows)
        assert len(raw)==5 and all(math.isclose(x,y,rel_tol=1e-10) for x,y in zip(raw,vals))
        med=stats.median(vals)
        processes.append(dict(block=b,layout=l,median_ms=med/1e6,min_ms=min(vals)/1e6,max_ms=max(vals)/1e6,rows_per_s=n*1e9/med))
    assert len(processes)==10 and {(r["block"],r["layout"]) for r in processes}=={(b,l) for b in range(1,6) for l in ("J2","C6")}
    with (folder/"process-medians.csv").open("w",newline="") as f:
        w=csv.DictWriter(f,fieldnames=list(processes[0]),lineterminator="\n")
        w.writeheader(); w.writerows(processes)
    pairs=[]
    for b in range(1,6):
        j,c=(next(r["median_ms"] for r in processes if r["block"]==b and r["layout"]==l) for l in ("J2","C6"))
        pairs.append(dict(block=b,J2_ms=j,C6_ms=c,C6_reduction_pct=100*(1-c/j)))
    with (folder/"paired-reductions.csv").open("w",newline="") as f:
        w=csv.DictWriter(f,fieldnames=list(pairs[0]),lineterminator="\n")
        w.writeheader(); w.writerows(pairs)
    for l in ("J2","C6"):
        vals=[r["median_ms"] for r in processes if r["layout"]==l]
        print(l, "process medians", [round(v,4) for v in vals], "median",stats.median(vals))
    print("paired reductions", [round(r["C6_reduction_pct"],4) for r in pairs])
    return processes,pairs

if __name__=="__main__":
    parser=argparse.ArgumentParser()
    parser.add_argument("folder")
    args=parser.parse_args()
    audit(args.folder)
