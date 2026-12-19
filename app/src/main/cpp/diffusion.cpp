#include "diffusion.h"

#include <atomic>
#include <memory>
#include <mutex>

#include "stable-diffusion.h"

namespace aurix {
namespace {

std::mutex g_run;      // one generation at a time
std::mutex g_context;  // guards g_active
sd_ctx_t* g_active = nullptr;
std::atomic<bool> g_cancelled{false};

struct OptDeleter { void operator()(sd_opt_t* p) const { sd_opt_free(p); } };
struct TensorDeleter { void operator()(sd_tensor_t* p) const { sd_tensor_free(p); } };
struct ResultDeleter { void operator()(sd_result_t* p) const { sd_result_free(p); } };
using Opt = std::unique_ptr<sd_opt_t, OptDeleter>;

// The model is released after every run so its memory is not held while idle.
struct ActiveContext {
    sd_ctx_t* ctx;
    explicit ActiveContext(sd_ctx_t* c) : ctx(c) {
        std::lock_guard<std::mutex> lock(g_context);
        g_active = c;
    }
    ~ActiveContext() {
        {
            std::lock_guard<std::mutex> lock(g_context);
            g_active = nullptr;
        }
        sd_ctx_free(ctx);
    }
};

void on_progress(const sd_generation_progress_t* event, void* data) {
    (*static_cast<const Progress*>(data))(event->stage ? event->stage : "", event->completed, event->total);
}

bool ok(sd_status_t status, std::string& error) {
    if (status == SD_STATUS_OK) return true;
    const char* detail = sd_get_last_error();
    if (status == SD_STATUS_CANCELLED) error = "Cancelled.";
    else if (status == SD_STATUS_OUT_OF_MEMORY) error = "Not enough free memory. Close other apps and try again.";
    else error = detail && *detail ? detail : "Image generation failed.";
    return false;
}

}  // namespace

void cancel() {
    g_cancelled = true;
    std::lock_guard<std::mutex> lock(g_context);
    if (g_active) sd_cancel_generation(g_active, SD_CANCEL_ALL);
}

std::vector<uint8_t> generate(const Request& r, const Progress& progress, std::string& error) {
    std::lock_guard<std::mutex> run(g_run);
    g_cancelled = false;
    if (r.width <= 0 || r.height <= 0 || r.rgb.size() != size_t(r.width) * r.height * 3) {
        error = "Invalid source image.";
        return {};
    }

    Opt model(sd_ctx_opt_create());
    sd_ctx_t* raw = nullptr;
    if (!model || !ok(sd_opt_set_string(model.get(), "model_path", r.model_path.c_str()), error) ||
        !ok(sd_opt_set_string(model.get(), "taesd_path", r.taesd_path.c_str()), error) ||
        !ok(sd_opt_set_int(model.get(), "n_threads", r.threads), error) ||
        !ok(sd_opt_set_bool(model.get(), "enable_mmap", true), error) ||
        !ok(sd_ctx_create(model.get(), &raw), error)) {
        return {};
    }
    ActiveContext active(raw);
    if (!ok(sd_ctx_set_progress_callback(raw, on_progress, const_cast<Progress*>(&progress), nullptr), error)) return {};

    const int64_t shape[] = {3, r.width, r.height};
    std::unique_ptr<sd_tensor_t, TensorDeleter> source(
        sd_tensor_create(SD_TENSOR_U8, 3, shape, r.rgb.data(), r.rgb.size()));
    Opt image(sd_img_gen_opt_create());
    if (!source || !image) {
        error = "Not enough free memory. Close other apps and try again.";
        return {};
    }
    sd_opt_t* o = image.get();
    if (!ok(sd_opt_set_string(o, "prompt", r.prompt.c_str()), error) ||
        !ok(sd_opt_set_string(o, "negative_prompt", r.negative_prompt.c_str()), error) ||
        !ok(sd_opt_set_int(o, "width", r.width), error) ||
        !ok(sd_opt_set_int(o, "height", r.height), error) ||
        !ok(sd_opt_set_int(o, "seed", r.seed), error) ||
        !ok(sd_opt_set_int(o, "sample.steps", r.steps), error) ||
        !ok(sd_opt_set_string(o, "sample.method", "lcm"), error) ||
        !ok(sd_opt_set_float(o, "sample.guidance.txt_cfg", 1.0), error) ||
        !ok(sd_opt_set_float(o, "strength", r.strength), error) ||
        !ok(sd_opt_set_tensor(o, "init_image", source.get()), error)) {
        return {};
    }
    if (g_cancelled) {
        error = "Cancelled.";
        return {};
    }

    sd_result_t* raw_result = nullptr;
    const sd_status_t status = sd_generate_image(raw, o, &raw_result);
    std::unique_ptr<sd_result_t, ResultDeleter> result(raw_result);
    if (!ok(status, error)) return {};

    const sd_tensor_t* out = sd_result_get_image(result.get(), 0);
    const size_t expected = r.rgb.size();
    if (!out || sd_tensor_type(out) != SD_TENSOR_U8 || sd_tensor_byte_size(out) != expected) {
        error = "The engine returned an unexpected image.";
        return {};
    }
    const auto* bytes = static_cast<const uint8_t*>(sd_tensor_data(out));
    return std::vector<uint8_t>(bytes, bytes + expected);
}

}  // namespace aurix
