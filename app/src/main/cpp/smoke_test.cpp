// Runs the app's exact generation code on a desktop machine, using raw RGB files.
// Usage: aurix_smoke MODEL TAESD IN.rgb WIDTH HEIGHT STRENGTH OUT.rgb "PROMPT"
#include <cstdio>
#include <cstdlib>
#include <fstream>
#include <iterator>
#include <thread>

#include "diffusion.h"

int main(int argc, char** argv) {
    if (argc != 9) return 2;
    aurix::Request r;
    r.model_path = argv[1];
    r.taesd_path = argv[2];
    std::ifstream in(argv[3], std::ios::binary);
    r.rgb.assign(std::istreambuf_iterator<char>(in), {});
    r.width = std::atoi(argv[4]);
    r.height = std::atoi(argv[5]);
    r.strength = float(std::atof(argv[6]));
    r.prompt = argv[8];
    r.seed = 42;
    r.threads = int(std::thread::hardware_concurrency());
    std::string error;
    const auto out = aurix::generate(r, [](const char* stage, int64_t done, int64_t total) {
        std::printf("%s %lld/%lld\n", stage, (long long)done, (long long)total);
    }, error);
    if (out.empty()) {
        std::fprintf(stderr, "FAILED: %s\n", error.c_str());
        return 1;
    }
    if (out == r.rgb) {
        std::fprintf(stderr, "FAILED: output is identical to the source photo\n");
        return 1;
    }
    std::ofstream(argv[7], std::ios::binary).write(reinterpret_cast<const char*>(out.data()), std::streamsize(out.size()));
    return 0;
}
