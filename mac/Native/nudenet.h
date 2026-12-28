// Detection models through the ONNX Runtime C API: NudeNet v3 (AGPL-3.0) as the deciding layer,
// in two sizes, and Marqo nsfw-image-detection-384 (Apache-2.0) as a first-layer filter.
#pragma once
enum { NUDE_SMALL = 0, NUDE_LARGE = 1, MARQO = 2 };
/// Loads a model into a slot. 0 on success.
int model_open(int slot, const char *model_path);
/// NudeNet: input 1x3xSxS RGB in 0..1 (S = side). out: strongest score of each of the 18 classes. 0 on success.
int nudenet_run(int slot, const float *input, int side, float *out18);
/// Marqo: input 1x3x384x384 normalised to -1..1. nsfw: the NSFW probability. 0 on success.
int marqo_run(const float *input, float *nsfw);
