package com.lingying.heying;

/** Every shot starts with no occlusion; automatic and manual masks are independent. */
enum OcclusionMode {
    UNSELECTED, AUTOMATIC, MANUAL;

    float visibility(float automaticOcclusion, ObjectLayers.Snapshot objects,
                     FusionMask.Snapshot brush, int pixel) {
        switch (this) {
            case AUTOMATIC:
                return 1f - FusionMask.clamp(automaticOcclusion, 0f, 1f);
            case MANUAL:
                return FusionMask.visibility(objects.occlusion(pixel, 0f),
                        (brush.erase[pixel] & 255) / 255f, (brush.restore[pixel] & 255) / 255f);
            default:
                return 1f;
        }
    }
}
