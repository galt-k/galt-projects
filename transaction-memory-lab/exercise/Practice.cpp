// Implement the C3/C4 loop and test it with the existing fixture loader.
// See README.md for the build command. Reference source files stay unchanged.
#include "queries.hpp"
#include <stdexcept>

Money indirect(const Input& a) {
    // Visit a.pointers in order. Each points to a Tx with status and cents.
    // Sum only successful (status 1) amounts strictly above a.limit.
    throw std::logic_error("Replace this line with your scan");
}
