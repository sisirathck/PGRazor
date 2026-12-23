#pragma once
#include "runtime_transport.h"
#include <cstring>

// A capture temporarily replaces the storage IV config, which turns off storage formatting
// on older readers as well. The snapshot lease owns the request.
inline uint64_t pgr_screenshot_request() {
    auto transport = static_cast<const PgrRuntimeTransportApi *>(pgrazor_runtime_transport_api(1));
    char text[24];
    uint32_t length = 0;
    if (!transport || transport->get_string(14, text, sizeof(text), &length)
            || length < 4 || length > 22 || std::memcmp(text, "SC|", 3) != 0) return 0;
    uint64_t request = 0;
    for (uint32_t i = 3; i < length; ++i) {
        if (text[i] < '0' || text[i] > '9') return 0;
        request = 10 * request + (text[i] - '0');
    }
    return request;
}
