# ADR-053 — Sky light fades through preview seas

**Date**: 2026-10-21 · **Status**: accepted (extends ADR-039)

The user: LOD sea floors lit as if no water were above. The real LODs
carry vanilla's light (a scan of the stored sections: 14 under the
surface, one less per block, 0 from 15 blocks down); the noise preview set
none, so its floors kept full sky light.

- `PreviewVoxels` gives each water voxel the sky light of its highest
  block, `15 - (sea - y)`, full when the voxel also holds the air above the
  sea; the floor's top face takes the light of the water in front of it.
- Checked in the Fabric dev client at the user's view (2394, 126, -162):
  the preview patch that stood out pale among the real frozen ocean is as
  dark as the real floor around it. Unit test `skyLightFadesThroughTheSea`.
