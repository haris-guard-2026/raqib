#include "nudenet.h"
#include "onnxruntime_c_api.h"
#include <math.h>
#include <stddef.h>

static const OrtApi *api;
static OrtEnv *env;
static OrtSession *sessions[3];
static OrtMemoryInfo *mem;

int model_open(int slot, const char *path) {
  if (slot < 0 || slot > 2) return 9;
  if (sessions[slot]) return 0;
  if (!api) {
    const OrtApi *a = OrtGetApiBase()->GetApi(ORT_API_VERSION);
    if (!a) return 1;
    if (a->CreateEnv(ORT_LOGGING_LEVEL_ERROR, "raqib", &env)) return 1;
    if (a->CreateCpuMemoryInfo(OrtArenaAllocator, OrtMemTypeDefault, &mem)) return 4;
    api = a; // set last: a failed start is tried again, never used half ready
  }
  OrtSessionOptions *o = NULL;
  if (api->CreateSessionOptions(&o)) return 2;
  api->SetIntraOpNumThreads(o, 2);
  OrtStatus *s = api->CreateSession(env, path, o, &sessions[slot]);
  api->ReleaseSessionOptions(o);
  if (s) { api->ReleaseStatus(s); sessions[slot] = NULL; return 3; }
  return 0;
}

static int run(OrtSession *session, const float *input, int64_t side, const char *inName, const char *outName, OrtValue **out) {
  const int64_t shape[4] = {1, 3, side, side};
  OrtValue *in = NULL;
  if (api->CreateTensorWithDataAsOrtValue(mem, (void *)input, sizeof(float) * 3 * side * side, shape, 4,
                                          ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT, &in)) return 2;
  OrtStatus *s = api->Run(session, NULL, &inName, (const OrtValue *const *)&in, 1, &outName, 1, out);
  api->ReleaseValue(in);
  if (s) { api->ReleaseStatus(s); return 3; }
  return 0;
}

int nudenet_run(int slot, const float *input, int side, float *out18) {
  if (slot < 0 || slot > 1 || !sessions[slot]) return 1;
  OrtValue *out = NULL;
  int r = run(sessions[slot], input, side, "images", "output0", &out);
  if (r) return r;
  // Output 1x22xN: rows 0-3 are the box, rows 4-21 the class scores for each of the N anchors.
  OrtTensorTypeAndShapeInfo *info = NULL; int64_t dims[3] = {0, 0, 0};
  api->GetTensorTypeAndShape(out, &info); api->GetDimensions(info, dims, 3); api->ReleaseTensorTypeAndShapeInfo(info);
  const int64_t anchors = dims[2];
  float *d = NULL; api->GetTensorMutableData(out, (void **)&d);
  for (int k = 0; k < 18; k++) {
    float best = 0; const float *row = d + (size_t)(4 + k) * anchors;
    for (int64_t a = 0; a < anchors; a++) if (row[a] > best) best = row[a];
    out18[k] = best;
  }
  api->ReleaseValue(out);
  return 0;
}

int marqo_run(const float *input, float *nsfw) {
  if (!sessions[MARQO]) return 1;
  OrtValue *out = NULL;
  int r = run(sessions[MARQO], input, 384, "input", "logits", &out);
  if (r) return r;
  float *d = NULL; api->GetTensorMutableData(out, (void **)&d);
  const float m = d[0] > d[1] ? d[0] : d[1];
  const float a = expf(d[0] - m), b = expf(d[1] - m);
  *nsfw = a / (a + b);
  api->ReleaseValue(out);
  return 0;
}
