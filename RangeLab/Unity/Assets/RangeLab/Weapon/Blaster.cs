// ARC-03 training blaster. Original art, geometry, sound and code by Team Arrakis.
// SPDX-License-Identifier: CC0-1.0
using System;
using System.Collections.Generic;
using UnityEngine;
using UnityEngine.Rendering;

namespace RangeLab
{
    /// <summary>Pure presentation. Call Fire only after the game resolves a manual shot.</summary>
    public sealed class Blaster : MonoBehaviour
    {
        // Model units are millimetres. Compress the entire camera-space rig uniformly
        // into the player's collision radius to prevent wall intersections.
        const float Scale = 0.000245f;
        const int Carbon = 0, Titanium = 1, Enamel = 2, Rubber = 3, Safety = 4, Cyan = 5, White = 6;
        readonly List<Mesh> meshes = new List<Mesh>(4);
        Material[] finishes;
        Transform rig, slide, flash, confirm;
        AudioSource audioBus;
        AudioClip pulse, ping;
        float speed, gaitAmount, gaitTime, breathing, sinceShot = 1f, sinceHit = 1f;

        public void Build(Camera view)
        {
            if (!view) throw new ArgumentNullException(nameof(view));
            if (rig)
            {
                rig.SetParent(view.transform, false);
                return;
            }
            Shader lit = Shader.Find("Universal Render Pipeline/Lit");
            Shader unlit = Shader.Find("Universal Render Pipeline/Unlit");
            if (!lit || !unlit)
                throw new InvalidOperationException("ARC-03 needs both URP Lit and URP Unlit in the build.");
            finishes = new[] {
                Finish(lit, "Carbon", 0x263645, .36f, .52f),
                Finish(lit, "Machined titanium", 0x778998, .64f, .59f),
                Finish(lit, "Ivory enamel", 0xE9E8DB, .08f, .39f),
                Finish(lit, "Rubber", 0x101A24, .01f, .24f),
                Finish(lit, "Safety orange", 0xFF672D, .07f, .40f),
                Finish(unlit, "Ion cell", 0x52F0FF),
                Finish(unlit, "Arc", 0xF1FFFF)
            };
            rig = Child(view.transform, "ARC-03");
            rig.localScale = Scale * Vector3.one;

            var fixedParts = new Parts();
            Receiver(fixedParts);
            Barrel(fixedParts);
            Sights(fixedParts);
            Foregrip(fixedParts);
            Bake(fixedParts, "Chassis");

            var carriage = new Parts();
            carriage.Block(Titanium, 0, 50, 70, 66, 18, 180, 4);
            carriage.Block(Carbon, 0, 59, 70, 56, 7, 165, 2);
            for (int i = 0; i < 7; ++i)
                carriage.Block(Rubber, 0, 63, 5 + i * 20, 52, 5, 9, 2);
            slide = Bake(carriage, "Reciprocating rail");

            // Localized geometry only. No camera shake or full-screen flash.
            var spark = new Parts();
            spark.Tube(White, 0, 0, 50, 13, 100, 8);
            for (int i = 0; i < 5; ++i)
            {
                float a = i * 2 * Mathf.PI / 5;
                spark.Block(Cyan, 22 * Mathf.Cos(a), 22 * Mathf.Sin(a), 18,
                    20, 6, i % 2 == 0 ? 59 : 40, 2, Quaternion.AngleAxis(a * Mathf.Rad2Deg, Vector3.forward));
            }
            flash = Bake(spark, "Emitter flare");
            flash.localPosition = new Vector3(0, 0, 563);
            flash.gameObject.SetActive(false);
            var indicator = new Parts();
            indicator.Block(White, 0, 51, -24, 39, 4, 3, 1);
            confirm = Bake(indicator, "Contact indicator");
            confirm.gameObject.SetActive(false);

            audioBus = rig.gameObject.AddComponent<AudioSource>();
            audioBus.playOnAwake = false;
            audioBus.spatialBlend = 0;
            audioBus.dopplerLevel = 0;
            pulse = Synthesize(false);
            ping = Synthesize(true);
            AnimateRig(0);
            rig.gameObject.SetActive(isActiveAndEnabled);
        }

        // Panel seams and vent pockets remain readable at handheld display sizes.
        static void Receiver(Parts p)
        {
            p.Block(Rubber, 0, -5, 139, 103, 101, 332, 15);
            p.Block(Carbon, 0, -6, 22, 116, 107, 76, 16);
            p.Block(Titanium, 0, -6, 58, 118, 109, 9, 18);
            p.Block(Enamel, 0, 0, 113, 121, 102, 95, 14);
            p.Block(Rubber, 0, 0, 166, 115, 95, 13, 12);
            p.Block(Enamel, 0, 0, 225, 118, 97, 101, 11);
            p.Block(Safety, 0, 0, 281, 117, 95, 8, 14);
            p.Block(Carbon, 0, 0, 296, 111, 91, 18, 16);
            // Recessed power cartridge, collar and retaining clips.
            p.Block(Titanium, -59, 4, 196, 13, 62, 130, 6);
            p.Block(Rubber, -65, 4, 196, 12, 52, 121, 4);
            p.Tube(Cyan, -67, 3, 196, 13, 116, 12);
            for (int i = 0; i < 6; ++i)
                p.Tube(Carbon, -67, 3, 143 + 21 * i, 18, 9, 10);
            p.Block(Safety, -66, 3, 136, 28, 40, 10, 5);
            p.Block(Carbon, -61, 3, 94, 7, 37, 47, 3);
            var axle = Quaternion.Euler(0, 90, 0);
            p.Tube(Titanium, -65, 4, 94, 13, 5, 12, axle);
            p.Tube(Rubber, -68, 4, 94, 6, 2, 6, axle);
            p.Block(Titanium, 0, 44, -12, 59, 18, 17, 5);
            p.Block(Rubber, 0, 45, -20, 49, 12, 3, 3);
            for (int k = -2; k <= 2; k++)
                p.Block(Cyan, 8 * k, 45, -23, 5, 6, 3, 1);
            p.Block(Rubber, 0, -96, 71, 70, 146, 81, 11, Quaternion.Euler(16, 0, 0));
        }

        static void Barrel(Parts p)
        {
            p.Tube(Titanium, 0, 0, 411, 37, 232, 12);
            p.Block(Carbon, 0, 1, 361, 97, 89, 106, 13);
            p.Block(Enamel, 0, 13, 363, 102, 73, 97, 14);
            for (int i = 0; i < 4; ++i)
                p.Block(Rubber, -51, 15, 334 + 19 * i, 6, 28, 10, 2, Quaternion.Euler(-22, 0, 0));
            p.Tube(Rubber, 0, 0, 416, 49, 11, 12);
            p.Tube(Safety, 0, 0, 426, 47, 9, 12);
            p.Tube(Carbon, 0, 0, 443, 46, 23, 12);
            for (int i = 0; i < 4; ++i)
                p.Tube(Rubber, 0, 0, 461 + 12 * i, 41, 6, 12);
            p.Tube(Cyan, 0, 0, 504, 38, 8, 12);
            p.Tube(Carbon, 0, 0, 526, 45, 32, 12);
            p.Tube(Titanium, 0, 0, 545, 41, 7, 12);
            p.Tube(Rubber, 0, 0, 556, 33, 14, 12);
        }

        static void Sights(Parts p)
        {
            // A low, open horseshoe sight leaves the center reticle unobstructed.
            p.Block(Rubber, 0, 52, 211, 79, 14, 69, 5);
            p.Block(Titanium, 0, 60, 211, 93, 11, 57, 4);
            for (int side = -1; side <= 1; side += 2)
            {
                p.Block(Carbon, side * 37, 78, 211, 20, 44, 50, 5);
                p.Block(Rubber, side * 37, 85, 184, 15, 24, 6, 3);
                p.Block(Cyan, side * 37, 86, 180, 6, 13, 3, 2);
                p.Block(Titanium, side * 41, 55, 365, 11, 22, 34, 4);
            }
            p.Block(Carbon, 0, 53, 400, 23, 21, 20, 5);
            p.Block(Safety, 0, 71, 400, 10, 19, 12, 3);
            p.Block(Cyan, 0, 73, 393, 5, 9, 3, 1);
        }

        static void Foregrip(Parts p)
        {
            p.Block(Rubber, 0, -68, 324, 73, 77, 130, 15);
            // Glove with a cuff, knuckle plates and articulated fingers.
            Quaternion wrist = Quaternion.Euler(25, 37, 0);
            p.Tube(Carbon, -132, -182, 143, 61, 268, 12, wrist);
            p.Tube(Titanium, -77, -139, 218, 65, 26, 12, wrist);
            p.Tube(Safety, -72, -135, 225, 65, 6, 12, wrist);
            p.Block(Rubber, -34, -93, 304, 119, 90, 129, 28, Quaternion.Euler(-12, 0, -16));
            for (int i = 0; i < 4; ++i)
            {
                float z = 267 + 29 * i;
                p.Block(Carbon, 23, -78, z, 96, 39, 26, 11, Quaternion.Euler(0, 0, 16));
                p.Block(Titanium, -74, -78, z, 32, 28, 24, 6);
            }
            p.Block(Rubber, -64, -45, 313, 47, 39, 94, 14, Quaternion.Euler(-16, 0, 0));
            p.Block(Carbon, -78, -36, 330, 27, 20, 46, 6, Quaternion.Euler(-16, 0, 0));
        }

        public void SetMovement(float speed01) => speed = Mathf.Clamp01(speed01);

        public void Fire(bool hit)
        {
            if (!rig || !isActiveAndEnabled) return;
            sinceShot = 0;
            audioBus.PlayOneShot(pulse, .59f);
            if (hit)
            {
                sinceHit = 0;
                audioBus.PlayOneShot(ping, .44f);
            }
            AnimateRig(0);
        }

        void LateUpdate()
        {
            if (rig) AnimateRig(Time.deltaTime);
        }

        void AnimateRig(float dt)
        {
            gaitAmount = Mathf.MoveTowards(gaitAmount, speed, dt * 5f);
            gaitTime += dt * 8.6f;
            breathing += dt * 2.25f;
            float kick = Mathf.Exp(-sinceShot * 19f);
            float bob = Mathf.Sin(gaitTime) * gaitAmount;
            rig.localPosition = new Vector3(158 + bob * 4,
                -146 + 1.5f * Mathf.Sin(breathing) + 3 * Mathf.Sin(2 * gaitTime) * gaitAmount,
                226 - kick * 18) * Scale;
            rig.localRotation = Quaternion.Euler(-3.6f - 3.8f * kick, -9.5f, -3.3f + bob * .75f);
            slide.localPosition = Vector3.back * (kick * 18);
            bool show = sinceShot < .064f;
            if (show != flash.gameObject.activeSelf) flash.gameObject.SetActive(show);
            if (show) flash.localScale = Vector3.one * Mathf.Clamp01(1 - sinceShot / .064f);
            if (confirm.gameObject.activeSelf != (sinceHit < .17f)) confirm.gameObject.SetActive(sinceHit < .17f);
            sinceShot = Mathf.Min(1, sinceShot + dt);
            sinceHit = Mathf.Min(1, sinceHit + dt);
        }

        void OnDisable()
        {
            if (audioBus) audioBus.Stop();
            if (rig) rig.gameObject.SetActive(false);
            speed = gaitAmount = 0;
            sinceShot = sinceHit = 1;
        }

        void OnEnable()
        {
            if (rig) rig.gameObject.SetActive(true);
        }

        static AudioClip Synthesize(bool contact)
        {
            const int rate = 24000;
            var data = new float[contact ? 6000 : 5640];
            var rng = new System.Random(2379);
            float low = 0;
            for (int i = 0; i < data.Length; ++i)
            {
                float t = (float)i / rate;
                // Short attack, decay and end ramp prevent clicks and leave room for another shot.
                float window = Mathf.Min(1, t * 1700) * Mathf.Clamp01((data.Length - 1 - i) / 300f);
                float a = 2 * Mathf.PI;
                if (contact)
                {
                    float u = Mathf.Max(0, t - .035f);
                    float v = Mathf.Max(0, t - .075f);
                    data[i] = window * (.34f * Mathf.Sin(a * 1046.5f * u) * Mathf.Exp(-u * 24) +
                        .25f * Mathf.Sin(a * 1568 * v) * Mathf.Exp(-v * 21));
                }
                else
                {
                    float noise = (float)rng.NextDouble() * 2 - 1;
                    low = Mathf.Lerp(low, noise, .26f);
                    float bass = Mathf.Sin(a * (108 * t + 4 * (1 - Mathf.Exp(-t * 56)))) * Mathf.Exp(-t * 27);
                    float arc = Mathf.Sin(a * (305 * t + 14 * (1 - Mathf.Exp(-t * 97)))) * Mathf.Exp(-t * 37);
                    float air = (.25f * noise + .40f * low) * Mathf.Exp(-t * 47);
                    float click = noise * Mathf.Exp(-Mathf.Abs(t - .081f) * 258);
                    data[i] = window * Mathf.Clamp(.41f * bass + .29f * arc + air + .11f * click, -.95f, .95f);
                }
            }
            var clip = AudioClip.Create(contact ? "ARC-03 contact" : "ARC-03 discharge", data.Length, 1, rate, false);
            clip.SetData(data, 0);
            return clip;
        }

        static Material Finish(Shader shader, string name, int rgb, float metal = 0, float polish = 0)
        {
            var mat = new Material(shader) { name = name };
            mat.SetColor("_BaseColor", new Color32((byte)(rgb >> 16), (byte)(rgb >> 8), (byte)rgb, 255));
            if (mat.HasProperty("_Metallic")) mat.SetFloat("_Metallic", metal);
            if (mat.HasProperty("_Smoothness")) mat.SetFloat("_Smoothness", polish);
            return mat;
        }

        static Transform Child(Transform parent, string name)
        {
            Transform child = new GameObject(name).transform;
            child.SetParent(parent, false);
            return child;
        }

        Transform Bake(Parts parts, string name)
        {
            var t = Child(rig, name);
            Mesh mesh = parts.Finish(name, finishes, out var materials);
            meshes.Add(mesh);
            t.gameObject.AddComponent<MeshFilter>().sharedMesh = mesh;
            var renderer = t.gameObject.AddComponent<MeshRenderer>();
            renderer.sharedMaterials = materials;
            renderer.shadowCastingMode = ShadowCastingMode.Off;
            renderer.receiveShadows = false;
            renderer.motionVectorGenerationMode = MotionVectorGenerationMode.ForceNoMotion;
            return t;
        }

        void OnDestroy()
        {
            if (rig) Destroy(rig.gameObject);
            foreach (Mesh mesh in meshes) if (mesh) Destroy(mesh);
            if (finishes != null) foreach (Material mat in finishes) if (mat) Destroy(mat);
            if (pulse) Destroy(pulse);
            if (ping) Destroy(ping);
        }

        // Generate hard-edged, chamfered solid profiles into one mesh per animated assembly.
        // No primitives, physics components, per-frame allocations or runtime texture downloads.
        sealed class Parts
        {
            readonly List<Vector3> vertices = new List<Vector3>();
            readonly Dictionary<int, List<int>> batches = new Dictionary<int, List<int>>();

            internal void Block(int surface, float x, float y, float z, float width, float height,
                float depth, float corner, Quaternion? orientation = null)
            {
                float w = width / 2, h = height / 2;
                float r = Mathf.Min(corner, .95f * Mathf.Min(w, h));
                var outline = new Vector2[] {
                    new Vector2(w, h-r), new Vector2(w-r, h), new Vector2(-w+r,h), new Vector2(-w,h-r),
                    new Vector2(-w,-h+r), new Vector2(-w+r,-h), new Vector2(w-r,-h), new Vector2(w,-h+r)
                };
                Solid(surface, new Vector3(x, y, z), outline, depth, orientation ?? Quaternion.identity);
            }

            internal void Tube(int surface, float x, float y, float z, float radius, float length,
                int sides, Quaternion? orientation = null)
            {
                var outline = new Vector2[sides];
                for (int i = 0; i < sides; ++i)
                {
                    float a = (i + .5f) * 2 * Mathf.PI / sides;
                    outline[i] = new Vector2(radius * Mathf.Cos(a), radius * Mathf.Sin(a));
                }
                Solid(surface, new Vector3(x, y, z), outline, length, orientation ?? Quaternion.identity);
            }

            void Solid(int surface, Vector3 center, Vector2[] outline, float depth, Quaternion rot)
            {
                if (!batches.TryGetValue(surface, out var tris)) batches.Add(surface, tris = new List<int>());
                int n = outline.Length;
                float max = 0;
                foreach (var v in outline) max = Mathf.Max(max, v.magnitude);
                float bevel = Mathf.Min(2.1f, Mathf.Min(depth * .18f, max * .11f));
                var rings = new Vector3[4 * n];
                for (int r = 0; r < 4; r++)
                {
                    float scale = r == 0 || r == 3 ? 1 - bevel / max : 1;
                    float z = (r < 2 ? -1 : 1) * (depth * .5f - (r == 1 || r == 2 ? bevel : 0));
                    for (int i = 0; i < n; ++i)
                        rings[r*n+i] = center + rot * new Vector3(outline[i].x * scale, outline[i].y * scale, z);
                }
                for (int i = 0; i < n; i++)
                {
                    int j = (i + 1) % n;
                    for (int r = 0; r < 3; ++r)
                    {
                        int a = r * n + i, b = r * n + j;
                        int index = vertices.Count;
                        vertices.Add(rings[a]); vertices.Add(rings[b]); vertices.Add(rings[b+n]); vertices.Add(rings[a+n]);
                        tris.Add(index); tris.Add(index+1); tris.Add(index+2);
                        tris.Add(index); tris.Add(index+2); tris.Add(index+3);
                    }
                }
                for (int end = 0; end < 2; end++)
                {
                    int index = vertices.Count;
                    for (int i = 0; i < n; i++) vertices.Add(rings[end * 3 * n + i]);
                    for (int i = 1; i < n - 1; ++i)
                    {
                        tris.Add(index);
                        tris.Add(index + i + 1 - end);
                        tris.Add(index + i + end);
                    }
                }
            }

            internal Mesh Finish(string name, Material[] finishes, out Material[] materials)
            {
                var mesh = new Mesh { name = name };
                mesh.SetVertices(vertices);
                mesh.subMeshCount = batches.Count;
                materials = new Material[batches.Count];
                int sub = 0;
                foreach (var pair in batches)
                {
                    materials[sub] = finishes[pair.Key];
                    mesh.SetTriangles(pair.Value, sub++, false);
                }
                mesh.RecalculateNormals();
                mesh.RecalculateBounds();
                mesh.UploadMeshData(true);
                return mesh;
            }
        }
    }
}
