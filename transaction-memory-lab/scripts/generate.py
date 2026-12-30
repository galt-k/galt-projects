"""Generate canonical little-endian input files and independent exact answers."""
from array import array
from pathlib import Path
from random import Random
import hashlib, json, struct, sys

ROOT = Path(__file__).resolve().parents[1]
DATA = ROOT / "data"
SIZES = (10_000, 100_000, 1_000_000, 5_000_000)
SEED = 20261229
LIMIT = 100_000
ROW = struct.Struct("<qqbi")  # id, cents, status, allocation slot
HEADER = struct.Struct("<8sqqq")  # magic, count, limit, expected sum
CASES = {
    "empty": ([], 0),
    "boundary": ([(99_999,1),(100_000,1),(100_001,1),(999_999,0)],100_001),
    "failed": ([(200_000,0),(300_000,0)],0),
    "wide": ([(2_000_000_000,1),(2_000_000_001,1)],4_000_000_001),
    "all": ([(100_001,1),(100_002,1),(100_003,1)],300_006)
}

def source(n):
    # The four combinations of success and above-threshold occur equally often.
    r = Random(SEED + n)
    kinds = bytearray([0,1,2,3]) * (n//4)
    r.shuffle(kinds)
    for k in kinds:
        yield r.randrange(1, LIMIT+1) + (k & 1)*LIMIT, k >> 1

def digest(path):
    h = hashlib.sha256()
    with path.open("rb") as f:
        for block in iter(lambda: f.read(1<<20), b""):
            h.update(block)
    return h.hexdigest()

def create(name, n, rows, known=None):
    slots = array("I", range(n))
    Random(SEED*17 + n).shuffle(slots)
    out = DATA / (name + ".bin")
    success = qualified = total = count = 0
    with out.open("wb") as f:
        f.write(bytes(HEADER.size))
        for i,(amount,status) in enumerate(rows):
            count += 1
            success += status
            if status == 1 and amount > LIMIT:
                qualified += 1
                total += amount
            f.write(ROW.pack(10_000_000_000+i, amount, status, slots[i]))
        assert count == n and total < 2**63
        if known is not None:
            assert total == known
        else:
            assert (success, qualified) == (n//2, n//4)
        f.seek(0)
        f.write(HEADER.pack(b"TXSCAN01", n, LIMIT, total))
    return dict(n=n, successful=success, qualifying=qualified, cents=total, sha256=digest(out))

def generate():
    DATA.mkdir(exist_ok=True)
    files = {}
    for name,(pairs,answer) in CASES.items():
        files[name] = create(name,len(pairs),pairs,answer)
    for n in SIZES:
        files[str(n)] = create(str(n),n,source(n))
        print(n,files[str(n)],flush=True)
    manifest = dict(seed=SEED,threshold=LIMIT,files=files)
    path = DATA / "manifest.json"
    path.write_text(json.dumps(manifest,indent=2)+"\n")
    frozen = ROOT / "checks/manifest.json"
    if frozen.exists() and manifest != json.loads(frozen.read_text()):
        sys.exit("Generated data differ from the frozen manifest. Check Python and generator versions.")

if __name__ == "__main__":
    generate()
