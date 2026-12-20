#include <jni.h>
#include <android/log.h>
#include <cctype>
#include <cstdlib>
#include <string>
#include <string_view>
#include <utility>
#include <vector>

namespace {

bool equalsIgnoreCase(std::string_view a, std::string_view b) {
    if (a.size() != b.size()) return false;
    for (size_t i = 0; i < a.size(); ++i) {
        if (std::tolower(static_cast<unsigned char>(a[i])) !=
            std::tolower(static_cast<unsigned char>(b[i]))) {
            return false;
        }
    }
    return true;
}

// Appends a Unicode code point as UTF-8 bytes to `out`.
void appendUtf8(std::string& out, unsigned long cp) {
    if (cp == 0 || cp > 0x10FFFFUL) {
        return;
    }
    if (cp <= 0x7FUL) {
        out.push_back(static_cast<char>(cp));
    } else if (cp <= 0x7FFUL) {
        out.push_back(static_cast<char>(0xC0UL | (cp >> 6)));
        out.push_back(static_cast<char>(0x80UL | (cp & 0x3FUL)));
    } else if (cp <= 0xFFFFUL) {
        out.push_back(static_cast<char>(0xE0UL | (cp >> 12)));
        out.push_back(static_cast<char>(0x80UL | ((cp >> 6) & 0x3FUL)));
        out.push_back(static_cast<char>(0x80UL | (cp & 0x3FUL)));
    } else {
        out.push_back(static_cast<char>(0xF0UL | (cp >> 18)));
        out.push_back(static_cast<char>(0x80UL | ((cp >> 12) & 0x3FUL)));
        out.push_back(static_cast<char>(0x80UL | ((cp >> 6) & 0x3FUL)));
        out.push_back(static_cast<char>(0x80UL | (cp & 0x3FUL)));
    }
}

std::string unescapeHtmlEntities(std::string_view input) {
    std::string out;
    out.reserve(input.size());

    size_t i = 0;
    const size_t n = input.size();
    while (i < n) {
        if (input[i] != '&') {
            out.push_back(input[i]);
            ++i;
            continue;
        }

        const size_t semi = input.find(';', i + 1);
        if (semi == std::string_view::npos || semi - i > 12) {
            out.push_back('&');
            ++i;
            continue;
        }

        const std::string_view entity = input.substr(i + 1, semi - i - 1);
        if (entity == "amp") {
            out.push_back('&');
            i = semi + 1;
        } else if (entity == "quot") {
            out.push_back('"');
            i = semi + 1;
        } else if (entity == "lt") {
            out.push_back('<');
            i = semi + 1;
        } else if (entity == "gt") {
            out.push_back('>');
            i = semi + 1;
        } else if (entity == "apos" || entity == "#39" || entity == "#x27" || entity == "#X27") {
            out.push_back('\'');
            i = semi + 1;
        } else if (entity.size() >= 2 && entity[0] == '#') {
            unsigned long cp = 0;
            bool valid = true;
            if (entity.size() >= 3 && (entity[1] == 'x' || entity[1] == 'X')) {
                for (size_t k = 2; k < entity.size(); ++k) {
                    const char c = entity[k];
                    cp <<= 4;
                    if (c >= '0' && c <= '9') cp |= static_cast<unsigned long>(c - '0');
                    else if (c >= 'a' && c <= 'f') cp |= static_cast<unsigned long>(c - 'a' + 10);
                    else if (c >= 'A' && c <= 'F') cp |= static_cast<unsigned long>(c - 'A' + 10);
                    else { valid = false; break; }
                }
            } else {
                for (size_t k = 1; k < entity.size(); ++k) {
                    const char c = entity[k];
                    if (c >= '0' && c <= '9') {
                        cp = cp * 10 + static_cast<unsigned long>(c - '0');
                    } else {
                        valid = false;
                        break;
                    }
                }
            }
            if (valid && cp > 0 && cp <= 0x10FFFFUL) {
                appendUtf8(out, cp);
                i = semi + 1;
            } else {
                out.push_back('&');
                ++i;
            }
        } else {
            out.push_back('&');
            ++i;
        }
    }

    return out;
}

// Parses attributes inside a `<meta ...>` tag body (after `<meta` and before `>`).
// Returns the value of `targetAttr` if found, or an empty string_view with `found = false`.
std::string_view findMetaAttr(std::string_view attrs, std::string_view targetAttr, bool& found) {
    found = false;
    size_t i = 0;
    const size_t n = attrs.size();

    while (i < n) {
        while (i < n && (std::isspace(static_cast<unsigned char>(attrs[i])) || attrs[i] == '/')) {
            ++i;
        }
        if (i >= n) break;

        const size_t nameStart = i;
        while (i < n && !std::isspace(static_cast<unsigned char>(attrs[i])) && attrs[i] != '=' && attrs[i] != '>') {
            ++i;
        }
        const std::string_view attrName = attrs.substr(nameStart, i - nameStart);

        while (i < n && std::isspace(static_cast<unsigned char>(attrs[i]))) {
            ++i;
        }
        if (i >= n || attrs[i] != '=') {
            continue;
        }
        ++i; // skip '='
        while (i < n && std::isspace(static_cast<unsigned char>(attrs[i]))) {
            ++i;
        }
        if (i >= n) break;

        std::string_view attrVal;
        if (attrs[i] == '"' || attrs[i] == '\'') {
            const char quote = attrs[i++];
            const size_t valStart = i;
            const size_t valEnd = attrs.find(quote, valStart);
            if (valEnd == std::string_view::npos) {
                break;
            }
            attrVal = attrs.substr(valStart, valEnd - valStart);
            i = valEnd + 1;
        } else {
            const size_t valStart = i;
            while (i < n && !std::isspace(static_cast<unsigned char>(attrs[i])) && attrs[i] != '>') {
                ++i;
            }
            attrVal = attrs.substr(valStart, i - valStart);
        }

        if (equalsIgnoreCase(attrName, targetAttr)) {
            found = true;
            return attrVal;
        }
    }
    return {};
}

// Finds the closing `>` of an HTML opening tag starting at `pos` (after `<tagname`),
// respecting single and double quoted attribute values.
size_t findTagEnd(std::string_view view, size_t pos) {
    char quote = '\0';
    const size_t n = view.size();
    for (size_t i = pos; i < n; ++i) {
        const char c = view[i];
        if (quote != '\0') {
            if (c == quote) {
                quote = '\0';
            }
        } else {
            if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '>') {
                return i;
            }
        }
    }
    return std::string_view::npos;
}

} // namespace

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_devson_vedinsta_nativeengine_NativeEngine_nativeExtractDataSjsScripts(
        JNIEnv* env,
        jobject /* this */,
        jstring html) {
    jclass strClass = env->FindClass("java/lang/String");
    if (strClass == nullptr) {
        return nullptr;
    }

    if (html == nullptr) {
        jobjectArray empty = env->NewObjectArray(0, strClass, nullptr);
        env->DeleteLocalRef(strClass);
        return empty;
    }

    const char* raw = env->GetStringUTFChars(html, nullptr);
    if (raw == nullptr) {
        jobjectArray empty = env->NewObjectArray(0, strClass, nullptr);
        env->DeleteLocalRef(strClass);
        return empty;
    }

    const jsize byteLen = env->GetStringUTFLength(html);
    const std::string_view view(raw, static_cast<size_t>(byteLen));

    std::vector<std::pair<size_t, size_t>> slices;
    constexpr std::string_view kOpenTag = "<script";
    constexpr std::string_view kCloseTag = "</script>";
    constexpr std::string_view kDataSjs = "data-sjs";

    size_t cursor = 0;
    while (cursor < view.size()) {
        const size_t openPos = view.find(kOpenTag, cursor);
        if (openPos == std::string_view::npos) {
            break;
        }

        const size_t afterName = openPos + kOpenTag.size();
        if (afterName < view.size()) {
            const char next = view[afterName];
            if (!std::isspace(static_cast<unsigned char>(next)) && next != '>') {
                cursor = afterName;
                continue;
            }
        }

        const size_t tagEnd = view.find('>', afterName);
        if (tagEnd == std::string_view::npos) {
            break;
        }

        const std::string_view attrs = view.substr(afterName, tagEnd - afterName);
        if (attrs.find(kDataSjs) == std::string_view::npos) {
            cursor = tagEnd + 1;
            continue;
        }

        const size_t bodyStart = tagEnd + 1;
        const size_t closePos = view.find(kCloseTag, bodyStart);
        if (closePos == std::string_view::npos) {
            break;
        }

        slices.emplace_back(bodyStart, closePos - bodyStart);
        cursor = closePos + kCloseTag.size();
    }

    jobjectArray result = env->NewObjectArray(static_cast<jsize>(slices.size()), strClass, nullptr);
    if (result != nullptr) {
        std::string scratch;
        for (size_t i = 0; i < slices.size(); ++i) {
            const auto [off, len] = slices[i];
            scratch.assign(view.data() + off, len);
            jstring item = env->NewStringUTF(scratch.c_str());
            if (item != nullptr) {
                env->SetObjectArrayElement(result, static_cast<jsize>(i), item);
                env->DeleteLocalRef(item);
            }
        }
    }

    env->ReleaseStringUTFChars(html, raw);
    env->DeleteLocalRef(strClass);
    return result;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_devson_vedinsta_nativeengine_NativeEngine_nativeExtractMetaTag(
        JNIEnv* env,
        jobject /* this */,
        jstring html,
        jstring propertyName) {
    if (html == nullptr || propertyName == nullptr) {
        return nullptr;
    }

    const char* rawHtml = env->GetStringUTFChars(html, nullptr);
    if (rawHtml == nullptr) {
        return nullptr;
    }
    const char* rawProp = env->GetStringUTFChars(propertyName, nullptr);
    if (rawProp == nullptr) {
        env->ReleaseStringUTFChars(html, rawHtml);
        return nullptr;
    }

    const jsize htmlLen = env->GetStringUTFLength(html);
    const jsize propLen = env->GetStringUTFLength(propertyName);
    const std::string_view view(rawHtml, static_cast<size_t>(htmlLen));
    const std::string_view targetProp(rawProp, static_cast<size_t>(propLen));

    constexpr std::string_view kMetaTag = "<meta";
    jstring result = nullptr;
    size_t cursor = 0;

    while (cursor < view.size()) {
        const size_t openPos = view.find(kMetaTag, cursor);
        if (openPos == std::string_view::npos) {
            break;
        }

        const size_t afterName = openPos + kMetaTag.size();
        if (afterName >= view.size() || !std::isspace(static_cast<unsigned char>(view[afterName]))) {
            cursor = afterName;
            continue;
        }

        const size_t tagEnd = findTagEnd(view, afterName);
        if (tagEnd == std::string_view::npos) {
            break;
        }

        const std::string_view attrs = view.substr(afterName, tagEnd - afterName);
        bool hasProp = false;
        const std::string_view propVal = findMetaAttr(attrs, "property", hasProp);
        bool matched = (hasProp && propVal == targetProp);
        if (!matched) {
            bool hasName = false;
            const std::string_view nameVal = findMetaAttr(attrs, "name", hasName);
            matched = (hasName && nameVal == targetProp);
        }

        if (matched) {
            bool hasContent = false;
            const std::string_view contentVal = findMetaAttr(attrs, "content", hasContent);
            if (hasContent) {
                const std::string unescaped = unescapeHtmlEntities(contentVal);
                result = env->NewStringUTF(unescaped.c_str());
                break;
            }
        }

        cursor = tagEnd + 1;
    }

    env->ReleaseStringUTFChars(propertyName, rawProp);
    env->ReleaseStringUTFChars(html, rawHtml);
    return result;
}
