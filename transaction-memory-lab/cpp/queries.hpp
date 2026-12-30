#pragma once
#include <cstdint>
#include <memory>
#include <vector>

using Money = std::int64_t;
using Status = std::int8_t;
struct Tx {
    std::int64_t id;
    Money cents;
    Status status;
};
struct Input {
    std::vector<std::int64_t> ids;
    std::vector<Money> amounts;
    std::vector<Status> statuses;
    std::vector<Tx> rows;
    std::vector<const Tx*> pointers;
    std::vector<std::unique_ptr<Tx>> owned;
    Money limit{}, answer{};
};
using Query = Money (*)(const Input&);
Money columns(const Input&);
Money contiguous(const Input&);
Money indirect(const Input&);
Money separate(const Input&);
