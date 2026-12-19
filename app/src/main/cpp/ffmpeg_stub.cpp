#include "dgl/ops/ffmpeg_process.h"

// Replaces stable-diffusion.cpp's ffmpeg_process.cpp; see CMakeLists.txt.
namespace sd::dgl::ops {
bool ffmpeg_available(bool) { return false; }
FFmpegOutput run_ffmpeg(const std::vector<std::filesystem::path>&, const std::vector<uint8_t>&, size_t) { return {}; }
}  // namespace sd::dgl::ops
