#include "queries.hpp"
#include <algorithm>
#include <bit>
#include <chrono>
#include <cstring>
#include <fstream>
#include <iomanip>
#include <iostream>
#include <numeric>
#include <stdexcept>
#include <string>
using namespace std;

namespace {
constexpr size_t header = 32, width = 21;
static_assert(endian::native == endian::little, "little-endian machine required");
template<class T> T read_at(const char* p) {
    T value;
    memcpy(&value, p, sizeof value); // Unaligned fields on disk.
    return value;
}
void require(bool condition, const string& message) {
    if (!condition) throw runtime_error(message);
}
size_t load(Input& a, int kind, const string& name) {
    ifstream f("data/"+name+".bin", ios::binary|ios::ate);
    require(f && f.tellg() >= streamoff(header), "bad input size");
    vector<char> buffer(static_cast<size_t>(f.tellg()));
    f.seekg(0);
    f.read(buffer.data(), static_cast<streamsize>(buffer.size()));
    const char* p = buffer.data();
    require(f && memcmp(p, "TXSCAN01", 8)==0, "bad magic");
    auto count = read_at<int64_t>(p+8);
    require(count >= 0 && count <= 5000000 && buffer.size()==header+width*count,"bad count");
    size_t n = static_cast<size_t>(count);
    a.limit = read_at<Money>(p+16);
    a.answer = read_at<Money>(p+24);
    auto row = [&](size_t i) {
        const char* r = p+header+i*width;
        return Tx{read_at<int64_t>(r),read_at<Money>(r+8),read_at<Status>(r+16)};
    };
    vector<size_t> row_at_slot(n,n);
    for (size_t i=0; i<n; ++i) {
        // Only C4 and C5 permute the allocation slots. C6 allocates in logical order.
        size_t slot = (kind==4 || kind==5) ? read_at<uint32_t>(p+header+i*width+17) : i;
        require(slot<n && row_at_slot[slot]==n,"invalid permutation");
        row_at_slot[slot]=i;
    }
    if (kind==1) {
        a.ids.resize(n); a.amounts.resize(n); a.statuses.resize(n);
    } else if (kind==5 || kind==6) {
        a.owned.resize(n);
    } else {
        a.rows.resize(n); // Never resize again once addresses escape.
        if (kind>=3) a.pointers.resize(n);
    }
    for (size_t slot=0; slot<n; ++slot) {
        size_t i = row_at_slot[slot];
        auto x = row(i);
        if (kind==1) {
            a.ids[i]=x.id; a.amounts[i]=x.cents; a.statuses[i]=x.status;
        } else if (kind==5 || kind==6) {
            a.owned[i] = make_unique<Tx>(x);
        } else {
            a.rows[slot]=x;
            if (kind>=3) a.pointers[i]=&a.rows[slot];
        }
    }
    for (size_t i=0; i<n; ++i) {
        Tx expected=row(i);
        Tx actual=kind==1 ? Tx{a.ids[i],a.amounts[i],a.statuses[i]} :
                  kind==2 ? a.rows[i] : (kind==5 || kind==6) ? *a.owned[i] : *a.pointers[i];
        require(expected.id==actual.id && expected.cents==actual.cents &&
                expected.status==actual.status, "changed logical row");
    }
    return n;
}
constexpr Query queries[]{nullptr,columns,contiguous,indirect,indirect,separate,separate};
void check(const Input& a, Query q) {
    require(q(a)==a.answer,"sum mismatch");
}
void measure(const Input& a, Query q, int warm, int samples, int ms) {
    using Clock=chrono::steady_clock;
    require(warm>=0 && samples>0 && ms>0, "bad intervals");
    cout << "phase,iteration,scans,elapsed_ns,ns_per_scan,cents\n";
    for (int it=0; it<warm+samples; ++it) {
        uint64_t scans=0;
        Money sum=0;
        auto start=Clock::now(), end=start;
        do {
            // External query translation unit, no LTO. Consume the result each time.
            sum=q(a);
            asm volatile("" : : "r"(sum) : "memory");
            ++scans;
            end=Clock::now();
        } while (end-start<chrono::milliseconds(ms));
        require(sum==a.answer,"timed sum mismatch");
        auto ns=chrono::duration_cast<chrono::nanoseconds>(end-start).count();
        cout << (it<warm ? "warmup" : "measure") << ',' << it+1 << ',' << scans
             << ',' << ns << ',' << setprecision(15) << double(ns)/scans << ',' << sum << '\n';
    }
    check(a,q);
}
}
int main(int argc, char** argv) try {
    require(argc>=2, "specify layout, verify or run");
    string command=argv[1];
    if (command=="layout") {
        cout<<"Tx bytes="<<sizeof(Tx)<<", alignment="<<alignof(Tx)
            <<", pointer bytes="<<sizeof(Tx*)<<", unique_ptr bytes="<<sizeof(unique_ptr<Tx>)
            <<", id/cents/status offsets="<<offsetof(Tx,id)<<"/"<<offsetof(Tx,cents)
            <<"/"<<offsetof(Tx,status)<<'\n';
    } else if (command=="verify") {
        require(argc>=3,"missing datasets");
        for (int j=2;j<argc;++j) {
            for (int k=1;k<=6;++k) {
                Input a;
                auto n=load(a,k,argv[j]);
                check(a,queries[k]);
                cout<<"C"<<k<<','<<argv[j]<<','<<n<<','<<queries[k](a)<<'\n';
            }
        }
    } else {
        require(command=="run" && argc==7,"run C1..C6 name warm samples milliseconds");
        string id=argv[2];
        require(id.size()==2 && id[0]=='C' && id[1]>='1' && id[1]<='6',"layout");
        int k=id[1]-'0';
        Input a;
        load(a,k,argv[3]);
        check(a,queries[k]);
        measure(a,queries[k],stoi(argv[4]),stoi(argv[5]),stoi(argv[6]));
    }
} catch (const exception& e) {
    cerr << e.what() << '\n';
    return 1;
}
