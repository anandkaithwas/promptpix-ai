#pragma once

#include <cstdint>
#include <functional>
#include <string>
#include <vector>

namespace aurix {

struct Request {
    std::string model_path;
    std::string taesd_path;
    std::string prompt;
    std::string negative_prompt;
    std::vector<uint8_t> rgb;  // width * height * 3, interleaved
    int width = 0;
    int height = 0;
    int steps = 8;
    float strength = 0.5f;
    int64_t seed = 0;
    int threads = 4;
};

// stage, completed steps, total steps (0 when unknown)
using Progress = std::function<void(const char*, int64_t, int64_t)>;

// Runs one image-to-image pass. Returns RGB bytes, or an empty vector with `error` set.
// Only one call may run at a time.
std::vector<uint8_t> generate(const Request& request, const Progress& progress, std::string& error);

// Safe to call from any thread.
void cancel();

}  // namespace aurix
