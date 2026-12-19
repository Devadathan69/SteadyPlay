# ARC-03 training blaster

The [model and sound generator](../Unity/Assets/RangeLab/Weapon/Blaster.cs) is original work for SteadyPlay Range Lab by Team Arrakis. Its source, procedural meshes, material definitions and generated audio cues are dedicated to the public domain under [CC0 1.0 Universal](https://creativecommons.org/publicdomain/zero/1.0/). The Unity runtime and URP remain covered by their own terms. No outside sound samples, textures or weapon models are bundled here.

## Runtime

Call `Build(camera)` once with the landscape first-person camera, a 68° vertical field of view and a 0.04 m near plane. Use one active AudioListener and include Universal Render Pipeline/Lit and Universal Render Pipeline/Unlit shaders in the player. The weapon creates a camera-relative viewmodel, batches its fixed parts by material and keeps the rail, flare and hit indicator as distinct moving assemblies. It has no collider.

Set `SetMovement(speed01)` from movement speed in the 0–1 range. After a manual fire event resolves against the world, call `Fire(hit)` once. The hit flag controls a small confirmation strip and a second sound. Recoil stays on the model. The component never changes the camera, player, firing rate, direction or gameplay input.

## Device checks

- Move, look and fire during the same gesture. Confirm that the reticle tracks look input while the rail cycles.
- Approach the doorway and walls, look up and down, and verify the model remains inside the camera frustum without crossing the center reticle.
- Miss a target, then hit one. Both actions play a short pulse. Only a hit adds the rising chime.
