// The glyph set onto the disc: the atlas descriptions out of the extracted
// guiexport.erf, the set's redirects (warden_glyphs.cc), and the changed descriptions
// into the override tree's packages/core/patch/, which the title reads in place of the
// archive's copies. At the title's load only: rewriting them while the game ran crashed
// its next load (BUG-061, run 350). On Android only - zlib and the file system;
// warden_glyphs.cc is the part the computer can check (tools/check_glyphs.py).

#include <strings.h>
#include <sys/stat.h>
#include <unistd.h>
#include <zlib.h>

#include <cerrno>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <sstream>
#include <string_view>

#include "warden_glyphs.h"
#include "xenia/base/logging.h"

namespace warden::glyphs {

namespace {

// guiexport.erf, an ERF V2.1 (tools/dao_erf.py): a 0x20-byte header with the entry
// count at 0x10, then 44-byte entries - a 32-byte name, offset, stored size, size -
// little-endian; an entry whose sizes differ is a zlib stream.
constexpr size_t kErfHeader = 0x20;
constexpr size_t kErfEntry = 44;
constexpr const char* kPatchFolder = "packages/core/patch";

uint32_t Le32(const uint8_t* p) {
  return uint32_t(p[0]) | uint32_t(p[1]) << 8 | uint32_t(p[2]) << 16 | uint32_t(p[3]) << 24;
}

bool ReadFile(const std::string& path, std::string& out) {
  std::ifstream in(path, std::ios::binary);
  if (!in) {
    return false;
  }
  std::stringstream text;
  text << in.rdbuf();
  out = text.str();
  return true;
}

// Every atlas description (atl_*_dat.xml) in the archive, by name.
bool ReadAtlases(const std::string& erf_path, std::map<std::string, std::string>& out,
                 std::string* error) {
  std::string erf;
  if (!ReadFile(erf_path, erf)) {
    *error = "cannot read " + erf_path;
    return false;
  }
  const auto* bytes = reinterpret_cast<const uint8_t*>(erf.data());
  if (erf.size() < kErfHeader || erf.compare(0, 8, "ERF V2.1") != 0) {
    *error = erf_path + " is not an ERF V2.1 archive";
    return false;
  }
  const uint32_t count = Le32(bytes + 0x10);
  if (kErfHeader + uint64_t(count) * kErfEntry > erf.size()) {
    *error = erf_path + ": its index runs past the end";
    return false;
  }
  for (uint32_t i = 0; i < count; ++i) {
    const uint8_t* entry = bytes + kErfHeader + size_t(i) * kErfEntry;
    const std::string name(reinterpret_cast<const char*>(entry),
                           strnlen(reinterpret_cast<const char*>(entry), 32));
    if (name.rfind("atl_", 0) != 0 || name.size() < 8 ||
        name.compare(name.size() - 8, 8, "_dat.xml") != 0) {
      continue;
    }
    const uint32_t offset = Le32(entry + 32);
    const uint32_t stored = Le32(entry + 36);
    const uint32_t size = Le32(entry + 40);
    if (uint64_t(offset) + stored > erf.size()) {
      *error = name + " runs past the end of the archive";
      return false;
    }
    std::string text(size, '\0');
    if (stored == size) {
      memcpy(text.data(), bytes + offset, size);
    } else {
      uLongf length = size;
      const int result = uncompress(reinterpret_cast<Bytef*>(text.data()), &length,
                                    bytes + offset, stored);
      if (result != Z_OK || length != size) {
        *error = name + ": zlib says " + std::to_string(result);
        return false;
      }
    }
    out[name] = std::move(text);
  }
  if (out.empty()) {
    *error = erf_path + " holds no atlas descriptions";
    return false;
  }
  return true;
}

bool MakeDirectories(const std::string& path) {
  std::string partial;
  std::stringstream parts(path);
  std::string part;
  if (!path.empty() && path[0] == '/') {
    partial = "/";
  }
  while (std::getline(parts, part, '/')) {
    if (part.empty()) {
      continue;
    }
    partial += part + "/";
    if (mkdir(partial.c_str(), 0700) != 0 && errno != EEXIST) {
      return false;
    }
  }
  return true;
}

// Written whole or not at all: a half-written description would break the UI.
bool WriteFile(const std::string& path, const std::string& text) {
  const std::string part = path + ".part";
  {
    std::ofstream out(part, std::ios::binary | std::ios::trunc);
    if (!out || !out.write(text.data(), std::streamsize(text.size()))) {
      return false;
    }
  }
  return rename(part.c_str(), path.c_str()) == 0;
}

}  // namespace

bool Apply(const std::string& game_data_dir, const std::string& override_root,
           const std::string& record, Set set, std::string* error) {
  std::string scratch;
  error = error ? error : &scratch;
  const std::string erf_path = game_data_dir + "/packages/core/data/guiexport.erf";
  // The archive's size and time: descriptions written from another copy are stale.
  std::string archive;
  {
    struct stat info;
    if (stat(erf_path.c_str(), &info) == 0) {
      archive = std::to_string(info.st_size) + " " + std::to_string(info.st_mtime);
    }
  }
  // What the last start wrote: "set <name>", "archive <size> <time>", then one path per
  // line under the tree.
  std::string previous_set;
  std::string previous_archive;
  std::vector<std::string> previous_files;
  {
    std::string text;
    if (ReadFile(record, text)) {
      std::stringstream lines(text);
      std::string line;
      while (std::getline(lines, line)) {
        if (line.rfind("set ", 0) == 0) {
          previous_set = line.substr(4);
        } else if (line.rfind("archive ", 0) == 0) {
          previous_archive = line.substr(8);
        } else if (!line.empty() && line.find("..") == std::string::npos) {
          previous_files.push_back(line);
        }
      }
    }
  }
  bool intact = previous_set == SetName(set) && previous_archive == archive;
  for (const std::string& file : previous_files) {
    struct stat info;
    intact = intact && stat((override_root + "/" + file).c_str(), &info) == 0;
  }
  if (intact) {
    XELOGI("glyphs: {} prompts, {} descriptions in place", SetName(set), previous_files.size());
    return true;
  }
  for (const std::string& file : previous_files) {
    unlink((override_root + "/" + file).c_str());
  }

  std::vector<std::string> written;
  if (set != Set::kXbox) {
    std::map<std::string, std::string> atlases;
    if (!ReadAtlases(erf_path, atlases, error)) {
      unlink(record.c_str());
      XELOGE("glyphs: {} - the game's own prompts", *error);
      return false;
    }
    std::string report;
    const auto changed = PatchAtlases(atlases, set, &report);
    const std::string folder = override_root + "/" + kPatchFolder;
    if (!MakeDirectories(folder)) {
      *error = "cannot create " + folder;
      unlink(record.c_str());
      XELOGE("glyphs: {} - the game's own prompts", *error);
      return false;
    }
    for (const auto& [name, text] : changed) {
      if (!WriteFile(folder + "/" + name, text)) {
        *error = "cannot write " + folder + "/" + name;
        XELOGE("glyphs: {}", *error);
        continue;
      }
      written.push_back(std::string(kPatchFolder) + "/" + name);
    }
    std::stringstream lines(report);
    std::string line;
    int shown = 0;
    while (std::getline(lines, line) && shown++ < 48) {
      XELOGI("glyphs:{}", line);
    }
  }
  std::string text = std::string("set ") + SetName(set) + "\narchive " + archive + "\n";
  for (const std::string& file : written) {
    text += file + "\n";
  }
  WriteFile(record, text);
  XELOGI("glyphs: {} prompts, {} descriptions written to {}", SetName(set), written.size(),
         override_root);
  return true;
}

namespace {

bool ReadErfEntry(const std::string& erf_path, const char* target_name, std::string& out,
                  std::string* error) {
  std::string erf;
  if (!ReadFile(erf_path, erf)) {
    *error = "cannot read " + erf_path;
    return false;
  }
  const auto* bytes = reinterpret_cast<const uint8_t*>(erf.data());
  if (erf.size() < kErfHeader || erf.compare(0, 8, "ERF V2.1") != 0) {
    *error = erf_path + " is not an ERF V2.1 archive";
    return false;
  }
  const uint32_t count = Le32(bytes + 0x10);
  if (kErfHeader + uint64_t(count) * kErfEntry > erf.size()) {
    *error = erf_path + ": its index runs past the end";
    return false;
  }
  const size_t target_len = strlen(target_name);
  for (uint32_t i = 0; i < count; ++i) {
    const uint8_t* entry = bytes + kErfHeader + size_t(i) * kErfEntry;
    const size_t name_len = strnlen(reinterpret_cast<const char*>(entry), 32);
    if (name_len != target_len || strncasecmp(reinterpret_cast<const char*>(entry), target_name,
                                              target_len) != 0) {
      continue;
    }
    const uint32_t offset = Le32(entry + 32);
    const uint32_t stored = Le32(entry + 36);
    const uint32_t size = Le32(entry + 40);
    if (uint64_t(offset) + stored > erf.size()) {
      *error = std::string(target_name) + " runs past the end of the archive";
      return false;
    }
    out.assign(size, '\0');
    if (stored == size) {
      memcpy(out.data(), bytes + offset, size);
    } else {
      uLongf length = size;
      const int result = uncompress(reinterpret_cast<Bytef*>(out.data()), &length,
                                    bytes + offset, stored);
      if (result != Z_OK || length != size) {
        *error = std::string(target_name) + ": zlib says " + std::to_string(result);
        return false;
      }
    }
    return true;
  }
  *error = std::string(target_name) + " not found in " + erf_path;
  return false;
}

bool ZlibInflate(const uint8_t* src, size_t src_len, std::string& out, int* zerr_out) {
  z_stream zs = {};
  zs.next_in = const_cast<Bytef*>(src);
  zs.avail_in = uInt(src_len);
  int res = inflateInit(&zs);
  if (res != Z_OK) {
    if (zerr_out) *zerr_out = res;
    return false;
  }
  out.clear();
  uint8_t chunk[16384];
  do {
    zs.next_out = chunk;
    zs.avail_out = sizeof(chunk);
    res = inflate(&zs, Z_NO_FLUSH);
    if (res != Z_OK && res != Z_STREAM_END) {
      inflateEnd(&zs);
      if (zerr_out) *zerr_out = res;
      return false;
    }
    const size_t produced = sizeof(chunk) - zs.avail_out;
    out.append(reinterpret_cast<const char*>(chunk), produced);
    if (out.size() > 8u * 1024u * 1024u) {
      inflateEnd(&zs);
      if (zerr_out) *zerr_out = Z_MEM_ERROR;
      return false;
    }
  } while (res != Z_STREAM_END);
  inflateEnd(&zs);
  if (zerr_out) *zerr_out = Z_OK;
  return true;
}

}  // namespace

bool ApplyMinimapVisibility(const std::string& game_data_dir, const std::string& override_root,
                            bool hide_minimap) {
  const std::string folder = override_root + "/" + kPatchFolder;
  const std::string target = folder + "/combinedhud.gfx";
  if (!hide_minimap) {
    unlink(target.c_str());
    XELOGI("minimap: top-right HUD minimap visible (default)");
    return true;
  }
  const std::string erf_path = game_data_dir + "/packages/core/data/guiexport.erf";
  std::string raw;
  std::string error;
  if (!ReadErfEntry(erf_path, "combinedhud.gfx", raw, &error)) {
    XELOGE("minimap: {}", error);
    return false;
  }
  if (raw.size() < 8) {
    XELOGE("minimap: combinedhud.gfx too small ({} bytes)", raw.size());
    return false;
  }
  const bool compressed =
      (raw[0] == 'C' && raw[1] == 'F' && raw[2] == 'X') ||
      (raw[0] == 'C' && raw[1] == 'W' && raw[2] == 'S');
  const bool uncompressed_sig =
      (raw[0] == 'G' && raw[1] == 'F' && raw[2] == 'X') ||
      (raw[0] == 'F' && raw[1] == 'W' && raw[2] == 'S');
  if (!compressed && !uncompressed_sig) {
    XELOGE("minimap: unexpected combinedhud.gfx signature");
    return false;
  }
  std::string full;
  if (compressed) {
    std::string body;
    int zerr = Z_OK;
    if (!ZlibInflate(reinterpret_cast<const uint8_t*>(raw.data() + 8), raw.size() - 8, body,
                     &zerr)) {
      XELOGE("minimap: combinedhud.gfx zlib inflate failed ({})", zerr);
      return false;
    }
    full.reserve(8 + body.size());
    full.append(raw.data(), 8);
    full.append(body);
  } else {
    full = std::move(raw);
  }
  // CombinedHUD.LoadMinimap body (22 bytes):
  //   Push "Minimap.gfx", 1, r1, "MM"; GetMember; Push "loadMovie"; CallMethod; Pop
  static constexpr uint8_t kLoadMinimapBody[22] = {
      0x96, 0x0B, 0x00, 0x08, 0x0C, 0x07, 0x01, 0x00, 0x00, 0x00, 0x04,
      0x01, 0x08, 0x0D, 0x4E, 0x96, 0x02, 0x00, 0x08, 0x0B, 0x52, 0x17};
  static constexpr uint8_t kReturnUndefined[22] = {
      0x96, 0x01, 0x00, 0x03, 0x3E, 0, 0, 0, 0, 0, 0,
      0,    0,    0,    0,    0,    0, 0, 0, 0, 0, 0};
  const std::string_view full_view(full);
  const std::string_view needle(reinterpret_cast<const char*>(kLoadMinimapBody),
                                sizeof(kLoadMinimapBody));
  const size_t pos = full_view.find(needle);
  if (pos == std::string_view::npos || full_view.find("Minimap.gfx") == std::string_view::npos) {
    XELOGE("minimap: LoadMinimap bytecode pattern not found in combinedhud.gfx");
    return false;
  }
  memcpy(full.data() + pos, kReturnUndefined, sizeof(kReturnUndefined));

  std::string out;
  if (compressed) {
    uLongf comp_len = compressBound(uLong(full.size() - 8));
    out.resize(8 + comp_len);
    memcpy(out.data(), full.data(), 8);
    const int res = compress(reinterpret_cast<Bytef*>(out.data() + 8), &comp_len,
                             reinterpret_cast<const Bytef*>(full.data() + 8),
                             uLong(full.size() - 8));
    if (res != Z_OK) {
      XELOGE("minimap: combinedhud.gfx zlib compress failed ({})", res);
      return false;
    }
    out.resize(8 + comp_len);
  } else {
    out = std::move(full);
  }
  if (!MakeDirectories(folder) || !WriteFile(target, out)) {
    XELOGE("minimap: failed to write {}", target);
    return false;
  }
  XELOGI("minimap: top-right HUD minimap hidden via patched combinedhud.gfx ({} bytes)",
         out.size());
  return true;
}

}  // namespace warden::glyphs
