"""Audit independent process windows from raw snapshots; never estimate missing counters."""
import argparse,csv,json,statistics as stats
from pathlib import Path

def write_csv(path, rows):
    with path.open("w",newline="") as f:
        w=csv.DictWriter(f,fieldnames=list(rows[0]),lineterminator="\n")
        w.writeheader()
        w.writerows(rows)

def audit(folder, legacy_scale=None):
    folder=Path(folder)
    config=json.loads((folder/"settings.json").read_text())
    if not (folder/"COMPLETE").exists():
        raise ValueError("Incomplete run")
    scale=1.0
    if config.get("cpu_time_units")!="nanoseconds":
        if legacy_scale is None: raise ValueError("Original run mislabeled CPU ticks; supply documented timebase numerator/denominator")
        scale=legacy_scale[0]/legacy_scale[1]
    rows=[]
    for block,layout in config["jobs"]:
        with (folder/f"b{block}-{layout}.csv").open() as f:
            raw=list(csv.DictReader(f))
        assert len(raw)==config["intervals"]
        pids=set()
        for i,r in enumerate(raw,1):
            d={k:int(v) for k,v in r.items() if k!="layout"}
            pids.add(d["pid"])
            assert r["layout"]==layout and d["interval"]==i
            assert d["rows_per_scan"]==config["n"] and d["scans"]==config["scans_per_interval"]
            assert d["expected_cents"]==config["input"]["cents"]
            delta=lambda k:d[k+"_after"]-d[k+"_before"]
            cycles,ins=delta("cycles"),delta("instructions")
            ok=cycles>0 and ins>0 and d["cycles_before"]>0 and d["instructions_before"]>0
            total=d["scans"]*d["rows_per_scan"]
            cpu=(delta("user_ns")+delta("system_ns"))*scale
            thread=delta("thread_cpu_ns")
            assert d["elapsed_ns"]>0 and thread>0 and cpu>=.9*thread
            rows.append(dict(block=block,layout=layout,pid=d["pid"],interval=i,
                scans=d["scans"],rows=total,cycles=cycles if ok else None,
                instructions=ins if ok else None,cycles_per_row=cycles/total if ok else None,
                instructions_per_row=ins/total if ok else None,cpi=cycles/ins if ok else None,
                diagnostic_ms_per_scan=d["elapsed_ns"]/d["scans"]/1e6,
                process_cpu_ns=cpu,query_thread_cpu_ns=thread,process_to_thread_cpu_ratio=cpu/thread,
                gc_delta=delta("gc") if d["gc_before"]>=0 else None,
                jit_ms_delta=delta("jit_ms") if d["jit_ms_before"]>=0 else None,
                footprint_bytes=d["physical_footprint_bytes_after"],resident_bytes=d["resident_bytes_after"],
                pageins=delta("pageins")))
        assert len(pids)==1
    assert len({r["pid"] for r in rows})==len(config["jobs"])
    write_csv(folder/"audited-intervals.csv",rows)
    metrics=["cycles_per_row","instructions_per_row","cpi","diagnostic_ms_per_scan","process_to_thread_cpu_ratio","footprint_bytes","resident_bytes"]
    processes=[]
    for block,layout in config["jobs"]:
        group=[r for r in rows if r["block"]==block and r["layout"]==layout]
        r=dict(block=block,layout=layout,pid=group[0]["pid"])
        for m in metrics:
            vals=[x[m] for x in group]
            r[m]=stats.median(vals) if all(v is not None for v in vals) else None
        for m in ("gc_delta","jit_ms_delta"):
            vals=[x[m] for x in group]
            r[m]=sum(vals) if all(v is not None for v in vals) else None
        processes.append(r)
    write_csv(folder/"audited-process-medians.csv",processes)
    for layout in ("J1","J2"):
        group=[r for r in processes if r["layout"]==layout]
        print(layout, len(group),"processes")
        for m in metrics:
            vals=[r[m] for r in group]
            print(m, [round(v,4) if v is not None else None for v in vals],
                "median",round(stats.median(vals),4) if all(v is not None for v in vals) else "NA")
        print("GC", [r["gc_delta"] for r in group], "JIT ms", [r["jit_ms_delta"] for r in group])
    return rows,processes

if __name__=="__main__":
    p=argparse.ArgumentParser()
    p.add_argument("folder")
    p.add_argument("--legacy-timebase",nargs=2,type=int,metavar=("NUM","DEN"))
    args=p.parse_args()
    audit(args.folder,args.legacy_timebase)
