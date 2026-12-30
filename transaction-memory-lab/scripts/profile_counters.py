"""Process-level diagnostic, not part of the primary JMH timing experiment."""
import csv
import ctypes
import json
import os
import platform
import random
import statistics as stats
import subprocess
import time
from pathlib import Path
from verify import inputs, CP, ROOT
from generate import digest

os.chdir(ROOT)
N=5_000_000
BLOCKS=3
WARM=300
WINDOWS=5
SCANS=40
SEED=20261230

def probe(cmd, output):
    try:
        p=subprocess.run(cmd,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,
                         timeout=20,text=True)
        output.write_text(f"{cmd!r}\nexit={p.returncode}\n{p.stdout}")
        return p.returncode
    except (OSError,subprocess.TimeoutExpired) as e:
        output.write_text(f"{cmd!r}\n{e!r}\n")
        return None

def main():
    manifest=inputs()
    assert manifest[str(N)]["cents"]==187552406054
    out=Path("runs")/(time.strftime("%Y%m%dT%H%M%SZ",time.gmtime())+"-counters")
    out.mkdir(parents=True)
    rng=random.Random(SEED)
    jobs=[]
    for b in range(1,BLOCKS+1):
        layouts=["J1","J2"]
        rng.shuffle(layouts)
        jobs.extend((b,l) for l in layouts)
    timebase=(ctypes.c_uint32*2)()
    if ctypes.CDLL("/usr/lib/libSystem.B.dylib").mach_timebase_info(timebase)!=0 or not timebase[1]:
        raise RuntimeError("Could not read Mach timebase")
    meta=dict(cpu_time_units="nanoseconds",mach_timebase=list(timebase),scope="whole JVM process",counter_api="proc_pid_rusage RUSAGE_INFO_V4",
              primary_timing=False,n=N,blocks=BLOCKS,warmup_scans=WARM,intervals=WINDOWS,
              scans_per_interval=SCANS,order_seed=SEED,jobs=jobs,platform=platform.platform(),
              input=manifest[str(N)],source_hashes={str(p):digest(p) for p in
              [Path("java/lab/CounterProbe.java"),Path("java/lab/Queries.java"),
               Path("java/lab/Scan.java"),Path("native/process_counters.c"),
               Path("scripts/profile_counters.py"),Path("scripts/profile-counters.sh")]})
    probes=[("xctrace-templates",["xctrace","list","templates"]),
            ("powermetrics",["/usr/bin/powermetrics","--samplers","tasks","--show-process-ipc","--show-process-amp","-i","1000","-n","1"]),
            ("java",["java","-version"]),
            ("power-before",["pmset","-g","batt"]),
            ("thermal-before",["pmset","-g","therm"])]
    meta["probe_status"]={}
    for name,cmd in probes:
        meta["probe_status"][name]=probe(cmd,out/(name+".txt"))
    (out/"settings.json").write_text(json.dumps(meta,indent=2)+"\n")
    result=[]
    for block,layout in jobs:
        prefix=out/f"b{block}-{layout}"
        args=["java","-Xms1g","-Xmx1g","-XX:+UseG1GC",
              "-Xlog:gc:file="+str(prefix)+".gc",
              "-Djava.library.path="+str(Path("build").resolve()),
              "-cp",CP,"lab.CounterProbe",layout,str(WARM),str(WINDOWS),str(SCANS)]
        prefix.with_suffix(".cmd.json").write_text(json.dumps(args)+"\n")
        print(f"Block {block}: {layout}",flush=True)
        with prefix.with_suffix(".csv").open("w") as raw,prefix.with_suffix(".stderr").open("w") as err:
            subprocess.run(args,stdout=raw,stderr=err,check=True)
        with prefix.with_suffix(".csv").open() as f:
            rows=list(csv.DictReader(f))
        assert len(rows)==WINDOWS
        for j,raw in enumerate(rows,1):
            d={k:int(v) for k,v in raw.items() if k!="layout"}
            assert raw["layout"]==layout and d["interval"]==j and d["scans"]==SCANS and d["rows_per_scan"]==N
            assert d["expected_cents"]==manifest[str(N)]["cents"]
            delta=lambda k:d[k+"_after"]-d[k+"_before"]
            cycles,ins=delta("cycles"),delta("instructions")
            available=cycles>0 and ins>0 and d["cycles_before"]>0 and d["instructions_before"]>0
            rows_count=SCANS*N
            cpu_ns=delta("user_ns")+delta("system_ns")
            thread_ns=delta("thread_cpu_ns")
            assert d["elapsed_ns"]>0 and cpu_ns>0 and thread_ns>0
            if cpu_ns < 0.9*thread_ns:
                raise ValueError("Process CPU time should include query thread CPU time; check units")
            result.append(dict(block=block,layout=layout,pid=d["pid"],interval=j,
                scans=SCANS,rows=rows_count,cycles=cycles if available else None,
                instructions=ins if available else None,
                cycles_per_row=cycles/rows_count if available else None,
                instructions_per_row=ins/rows_count if available else None,
                cpi=cycles/ins if available else None,
                diagnostic_ms_per_scan=d["elapsed_ns"]/SCANS/1e6,
                process_cpu_ns=cpu_ns,query_thread_cpu_ns=thread_ns,
                process_to_thread_cpu_ratio=cpu_ns/thread_ns,
                gc_delta=delta("gc") if d["gc_before"]>=0 else None,
                jit_ms_delta=delta("jit_ms") if d["jit_ms_before"]>=0 else None,
                footprint_bytes=d["physical_footprint_bytes_after"],
                resident_bytes=d["resident_bytes_after"],pageins=delta("pageins")))
    with (out/"intervals.csv").open("w",newline="") as f:
        writer=csv.DictWriter(f,fieldnames=list(result[0]),lineterminator="\n")
        writer.writeheader(); writer.writerows(result)
    fields=["cycles_per_row","instructions_per_row","cpi","diagnostic_ms_per_scan",
            "process_to_thread_cpu_ratio","footprint_bytes","resident_bytes"]
    processes=[]
    for block,layout in jobs:
        rr=[r for r in result if (r["block"],r["layout"])==(block,layout)]
        row=dict(block=block,layout=layout,pid=rr[0]["pid"])
        for f in fields:
            vals=[r[f] for r in rr]
            row[f]=stats.median(vals) if all(v is not None for v in vals) else None
        row["gc_delta"]=sum(r["gc_delta"] for r in rr) if all(r["gc_delta"] is not None for r in rr) else None
        row["jit_ms_delta"]=sum(r["jit_ms_delta"] for r in rr) if all(r["jit_ms_delta"] is not None for r in rr) else None
        processes.append(row)
    with (out/"process-medians.csv").open("w",newline="") as f:
        writer=csv.DictWriter(f,fieldnames=list(processes[0]),lineterminator="\n")
        writer.writeheader(); writer.writerows(processes)
    for name,cmd in [("power-after",["pmset","-g","batt"]),("thermal-after",["pmset","-g","therm"])]:
        probe(cmd,out/(name+".txt"))
    (out/"COMPLETE").write_text("All six diagnostic processes completed.\n")
    print(out,flush=True)
if __name__=="__main__":
    main()
