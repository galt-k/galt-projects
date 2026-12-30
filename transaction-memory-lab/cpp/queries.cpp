#include "queries.hpp"

Money columns(const Input& a) {
    Money total = 0;
    for (std::size_t i = 0; i < a.statuses.size(); ++i) {
        if (a.statuses[i] == 1 && a.amounts[i] > a.limit) total += a.amounts[i];
    }
    return total;
}

Money contiguous(const Input& a) {
    Money total = 0;
    for (const Tx& tx : a.rows) {
        if (tx.status == 1 && tx.cents > a.limit) total += tx.cents;
    }
    return total;
}

// Shared by C3 and C4. Neither path does any shuffling in the scan.
Money indirect(const Input& a) {
    Money total = 0;
    for (const Tx* tx : a.pointers) {
        if (tx->status == 1 && tx->cents > a.limit) total += tx->cents;
    }
    return total;
}

// C5 and C6 use identical scan code; allocation order differs in the loader.
Money separate(const Input& a) {
    Money total = 0;
    for (const auto& tx : a.owned) {
        if (tx->status == 1 && tx->cents > a.limit) total += tx->cents;
    }
    return total;
}
