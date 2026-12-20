using System;
using System.Collections.Generic;
using UnityEngine;

namespace RangeLab
{
    // Android owns the game simulation. Unity supplies only game-window input, rendering and manual shots.
    public sealed partial class RangeHost : MonoBehaviour
    {
        AndroidJavaObject engine, link;
        Camera view;
        Blaster blaster;
        Arena arena;
        readonly int[] fingers = { -1, -1, -1 };
        readonly Dictionary<Button, Rect> buttons = new Dictionary<Button, Rect>();
        enum Button { Controls, Close, Raw, Standard, Personal, Strength, Calibrate, Begin, Cancel,
                      Reset, Replay, Back, Camera0, Camera1, Camera2, Map, Export }
        int buttonOwner = -1, sequence = -1, ack = -1, requested, strength = 75, hits;
        Button pressed;
        bool focused, paused, active, connected, overlayOpen, local, confirm;
        bool showMap = true;
        long nextShot, hitUntil, readAt;
        string prompt = "", result = "", error = "";
        float[] state = new float[30];
        bool Calibrating => state[15] == 1 || state[15] == 2;
        bool Calibrated => state[16] == 1;
        bool PlayingBack => state[13] >= 0;
        int LaneCount => (int)state[28];
        bool HasMovement => state[29] > 0;
        const float H = 720, Radius = 108;
        float W, scale;
        Vector2 offset, stick;
        Vector2 Home => new Vector2(193, H - 178);
        Vector2 Trigger => new Vector2(W - 152, H - 164);
        static long Clock => (long)(Time.realtimeSinceStartupAsDouble * 1000.0);
        static readonly string[] Names = { "Raw", "Standard", "Personalized" };
        static readonly Color[] Tones = { new Color32(255,184,99,255), new Color32(92,235,248,255), new Color32(194,250,99,255) };

        void Awake()
        {
            Application.targetFrameRate = 60;
            QualitySettings.vSyncCount = 0;
            Screen.sleepTimeout = SleepTimeout.NeverSleep;
            Input.multiTouchEnabled = true;
            state[13] = -1;
            Resize();
            stick = Home;
            view = new GameObject("Player view", typeof(AudioListener)).AddComponent<Camera>();
            view.tag = "MainCamera";
            view.fieldOfView = 68;
            view.nearClipPlane = .04f;
            view.farClipPlane = 55f;
            view.clearFlags = CameraClearFlags.SolidColor;
            view.backgroundColor = new Color32(24,51,72,255);
            view.transform.position = Vector3.up * 1.62f;
            arena = new GameObject("Bay 01").AddComponent<Arena>();
            arena.Build();
            blaster = gameObject.AddComponent<Blaster>();
            blaster.Build(view);
            Physics.SyncTransforms();
#if UNITY_ANDROID && !UNITY_EDITOR
            try
            {
                engine = new AndroidJavaObject("dev.steadyplay.range.RangeEngine");
                if (!engine.Call<bool>("selfCheck"))
                    throw new InvalidOperationException("UnityBridge trace check failed");
                Debug.Log("Range Lab bridge verified on " + SystemInfo.deviceModel + " / " + SystemInfo.operatingSystem);
                state = engine.Call<float[]>("tick", Clock);
            }
            catch (Exception ex)
            {
                error = "Steering SDK unavailable. Check the Android plugins.";
                Debug.LogException(ex);
                return;
            }
            try
            {
                using (var player = new AndroidJavaClass("com.unity3d.player.UnityPlayer"))
                using (var activity = player.GetStatic<AndroidJavaObject>("currentActivity"))
                    link = new AndroidJavaObject("dev.steadyplay.range.CompanionLink", activity);
            }
            catch (AndroidJavaException ex)
            {
                // The offline game never depends on the presence of the companion.
                Debug.LogWarning("Companion binding unavailable. " + ex.Message);
            }
            focused = Application.isFocused;
            SyncLife();
#else
            error = "Arena preview   /   Run the Android build for touch and replay";
#endif
        }

        void Resize()
        {
            var a = Screen.safeArea;
            float ix = Mathf.Max(a.xMin, Screen.width - a.xMax);
            float iy = Mathf.Max(a.yMin, Screen.height - a.yMax);
            float sw = Mathf.Max(1, Screen.width - 2 * ix);
            float sh = Mathf.Max(1, Screen.height - 2 * iy);
            scale = Mathf.Min(sw / 1250f, sh / H);
            W = sw / scale;
            offset = new Vector2(ix, (Screen.height - H * scale) / 2);
        }

        void OnApplicationFocus(bool value) { focused = value; SyncLife(); }
        void OnApplicationPause(bool value) { paused = value; SyncLife(); }

        void SyncLife()
        {
            if (engine == null || error.Length != 0) return;
            bool next = focused && !paused;
            if (active == next) return;
            active = next;
            if (active) link?.Call("resume");
            else
            {
                link?.Call("pause");
                Disconnect();
            }
        }

        void OnDestroy()
        {
            if (link != null) { link.Call("dispose"); link.Dispose(); }
            engine?.Dispose();
            if (circle) Destroy(circle);
            if (ring) Destroy(ring);
        }

        void ClearHands()
        {
            for (int i = 0; i < 3; i++) fingers[i] = -1;
            stick = Home;
            buttonOwner = -1;
            buttons.Clear();
        }

        void Disconnect()
        {
            ClearHands();
            engine.Call("disconnect");
            connected = overlayOpen = local = confirm = false;
            requested = 0;
            strength = 75;
            sequence = ack = -1;
        }

        void Configure() => engine.Call<int>("configure", requested, strength);
        void SyncLink()
        {
            if (link == null) return;
            var offer = link.Call<int[]>("poll");
            if (offer[0] == 0)
            {
                if (connected) Disconnect();
                return;
            }
            bool expanded = offer[4] == 1;
            if (!connected || expanded != overlayOpen)
            {
                ClearHands();
                engine.Call("cancel");
                local = confirm = false;
                overlayOpen = expanded;
            }
            connected = true;
            if (sequence == offer[1]) return;
            sequence = offer[1];
            requested = offer[2];
            strength = offer[3];
            Configure();
            ack = -1;
        }

        void Update()
        {
            Resize();
            if (!active || engine == null) return;
            long now = Clock;
            SyncLink();
            bool wasCalibrating = Calibrating;
            bool frozen = state[27] > 0;
            if (!overlayOpen)
            {
                // End existing contacts first when a new gesture begins on the same frame.
                int count = Input.touchCount;
                for (int pass = 0; pass < 2; pass++)
                for (int i = 0; i < count; i++)
                {
                    var t = Input.GetTouch(i);
                    if ((pass == 1) != (t.phase == TouchPhase.Began)) continue;
                    if (t.phase == TouchPhase.Stationary) continue;
                    var point = (new Vector2(t.position.x, Screen.height - t.position.y) - offset) / scale;
                    int phase = t.phase == TouchPhase.Began ? 0 : t.phase == TouchPhase.Moved ? 1 :
                                t.phase == TouchPhase.Ended ? 2 : 3;
                    Contact(t.fingerId, phase, now, point);
                }
            }
            state = engine.Call<float[]>("tick", now);
            if ((wasCalibrating && !Calibrating) || (!frozen && state[27] > 0)) ClearHands();
            int applied = (int)state[17], amount = (int)state[18];
            int answer = applied + 4 * amount + (Calibrated ? 512 : 0);
            if (connected && answer != ack)
            {
                link.Call("acknowledge", sequence, applied, amount, Calibrated);
                ack = answer;
            }
            view.transform.SetPositionAndRotation(new Vector3(state[0],1.62f,state[1]),
                                                 Quaternion.Euler(state[3],state[2],0));
            blaster.SetMovement(Calibrating ? 0 : new Vector2(state[4],state[5]).magnitude);
            if (!overlayOpen && !PlayingBack && !Calibrating && !local && !confirm &&
                (state[7] > 0 || (state[6] > 0 && now >= nextShot)))
            {
                bool hit = arena.Shoot(new Ray(view.transform.position, view.transform.forward));
                if (hit) { hits++; hitUntil = now + 170; }
                blaster.Fire(hit);
                nextShot = now + 165;
            }
            if (now >= readAt)
            {
                if (state[15] != 0) prompt = engine.Call<string>("cue");
                if (PlayingBack) result = engine.Call<string>("report");
                readAt = now + 90;
            }
        }

        void Contact(int id, int phase, long now, Vector2 p)
        {
            if (phase == 0)
            {
                foreach (var item in buttons)
                {
                    if (!item.Value.Contains(p)) continue;
                    if (buttonOwner < 0)
                    {
                        buttonOwner = id;
                        pressed = item.Key;
                        if (pressed == Button.Strength) SetSlider(p.x, item.Value);
                    }
                    return;
                }
                if (local || confirm || PlayingBack || state[27] > 0 || state[15] == 2 || p.y < 110) return;
                int pick = p.x < W * .48f ? 0 : Vector2.Distance(p,Trigger) <= 94 ? 2 : 1;
                if ((Calibrating && pick != 0) || fingers[pick] >= 0 || Array.IndexOf(fingers,id) >= 0) return;
                fingers[pick] = id;
                if (pick == 0 && !Calibrating && Vector2.Distance(p,Home) > Radius + 30)
                    stick = new Vector2(Mathf.Clamp(p.x,Radius,W * .48f - Radius),
                                        Mathf.Clamp(p.y,110 + Radius,H - Radius));
            }
            if (buttonOwner == id)
            {
                if (buttons.TryGetValue(pressed, out var rect))
                {
                    if (pressed == Button.Strength && phase < 3) SetSlider(p.x,rect);
                    if (phase == 2 && rect.Contains(p)) InvokeAction(pressed);
                }
                if (phase >= 2) buttonOwner = -1;
                return;
            }
            int kind = Array.IndexOf(fingers, id);
            if (kind < 0) return;
            Vector2 v = kind == 0 ? Vector2.ClampMagnitude((p - stick) / Radius,1) :
                        kind == 1 ? p * (scale / Screen.height) : Vector2.zero;
            engine.Call("input", id, kind, phase, now, v.x, -v.y);
            if (phase >= 2)
            {
                fingers[kind] = -1;
                if (kind == 0) stick = Home;
            }
        }

        void SetSlider(float x, Rect r)
        {
            if (connected || !local) return;
            strength = Mathf.RoundToInt(Mathf.InverseLerp(r.xMin,r.xMax,x) * 100);
            Configure();
        }

        void InvokeAction(Button button)
        {
            if (button == Button.Strength) return;
            if (button == Button.Map) { showMap = !showMap; return; }
            if (button == Button.Export)
            {
                using (var snapshot = engine.Call<AndroidJavaObject>("movementSnapshot"))
                using (var player = new AndroidJavaClass("com.unity3d.player.UnityPlayer"))
                using (var activity = player.GetStatic<AndroidJavaObject>("currentActivity"))
                using (var export = new AndroidJavaClass("dev.steadyplay.performance.MovementExport"))
                {
                    if (snapshot != null) export.CallStatic("save", activity, snapshot, "steadyplay-range-lab.csv");
                }
                return;
            }
            ClearHands();
            switch (button)
            {
                case Button.Controls:
                    if (!connected) { engine.Call("cancel"); local = true; }
                    break;
                case Button.Close: local = false; break;
                case Button.Raw: case Button.Standard: case Button.Personal:
                    if (!connected && local) { requested = (int)button - (int)Button.Raw; Configure(); }
                    break;
                case Button.Calibrate: engine.Call("cancel"); confirm = true; break;
                case Button.Cancel: confirm = false; break;
                case Button.Begin: case Button.Reset:
                    confirm = false;
                    hits = 0;
                    hitUntil = nextShot = readAt = 0;
                    arena.ResetTargets();
                    engine.Call(button == Button.Begin ? "calibrate" : "reset");
                    break;
                case Button.Replay: case Button.Camera0: case Button.Camera1: case Button.Camera2:
                    int mode = button == Button.Replay ? 0 : (int)button - (int)Button.Camera0;
                    if (engine.Call<bool>("replay",mode)) { result = ""; readAt = 0; }
                    break;
                case Button.Back: engine.Call("stopReplay"); break;
            }
        }
    }
}
