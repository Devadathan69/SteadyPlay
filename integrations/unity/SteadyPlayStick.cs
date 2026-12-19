using System;
using UnityEngine;
using UnityEngine.EventSystems;

namespace SteadyPlay
{
    // Attach to the stationary, raycastable uGUI pad. Read Value once per game tick.
    [RequireComponent(typeof(RectTransform))]
    public sealed class SteadyPlayStick : MonoBehaviour, IPointerDownHandler,
        IInitializePotentialDragHandler, IDragHandler, IPointerUpHandler, ICancelHandler
    {
        [Range(0f, 1f)] public float strength = 1f;
        private int? owner;
        private Vector2 raw;
#if UNITY_ANDROID && !UNITY_EDITOR
        private AndroidJavaObject bridge;
        private static long Now => (long)(Time.realtimeSinceStartupAsDouble * 1000.0);
#endif

        public Vector2 Value
        {
            get
            {
                if (!owner.HasValue) return Vector2.zero;
#if UNITY_ANDROID && !UNITY_EDITOR
                if (bridge != null)
                {
                    float[] value = bridge.Call<float[]>("read", Now);
                    return new Vector2(value[0], value[1]);
                }
#endif
                return raw;
            }
        }

        private void OnEnable()
        {
#if UNITY_ANDROID && !UNITY_EDITOR
            try { bridge = new AndroidJavaObject("dev.steadyplay.sdk.UnityBridge"); }
            catch (AndroidJavaException error)
            {
                Debug.LogWarning("SteadyPlay unavailable. Using raw input. " + error.Message);
            }
#endif
        }

        public bool UseProfile(byte[] record, string grip, int rotation)
        {
#if UNITY_ANDROID && !UNITY_EDITOR
            if (owner.HasValue || bridge == null) return false;
            return bridge.Call<bool>("useProfile",
                record == null ? "" : Convert.ToBase64String(record), grip ?? "", rotation);
#else
            return false;
#endif
        }

        public void ClearProfile()
        {
            Stop();
#if UNITY_ANDROID && !UNITY_EDITOR
            bridge?.Call("clearProfile");
#endif
        }

        private bool Position(PointerEventData e, out Vector2 value)
        {
            var pad = (RectTransform)transform;
            var bounds = pad.rect;
            float radius = Mathf.Min(bounds.width, bounds.height) * 0.5f;
            value = Vector2.zero;
            if (radius <= 0f || !RectTransformUtility.ScreenPointToLocalPointInRectangle(
                    pad, e.position, e.pressEventCamera, out var local)) return false;
            value = Vector2.ClampMagnitude((local - bounds.center) / radius, 1f);
            return true;
        }

        public void OnInitializePotentialDrag(PointerEventData e) => e.useDragThreshold = false;

        public void OnPointerDown(PointerEventData e)
        {
            if (owner.HasValue || !Position(e, out raw)) return;
            owner = e.pointerId;
#if UNITY_ANDROID && !UNITY_EDITOR
            bridge?.Call("begin", e.pointerId, Now, raw.x, raw.y, strength);
#endif
        }

        public void OnDrag(PointerEventData e)
        {
            if (owner != e.pointerId) return;
            if (!Position(e, out raw)) { Stop(); return; }
#if UNITY_ANDROID && !UNITY_EDITOR
            bridge?.Call("move", e.pointerId, Now, raw.x, raw.y);
#endif
        }

        public void OnPointerUp(PointerEventData e)
        {
            if (owner != e.pointerId) return;
            owner = null;
            raw = Vector2.zero;
#if UNITY_ANDROID && !UNITY_EDITOR
            bridge?.Call("end", e.pointerId, Now);
#endif
        }

        private void Stop()
        {
            owner = null;
            raw = Vector2.zero;
#if UNITY_ANDROID && !UNITY_EDITOR
            bridge?.Call("cancel");
#endif
        }

        public void OnCancel(BaseEventData e) => Stop();
        private void OnApplicationFocus(bool focused) { if (!focused) Stop(); }
        private void OnApplicationPause(bool paused) { if (paused) Stop(); }
        private void OnDisable()
        {
            Stop();
#if UNITY_ANDROID && !UNITY_EDITOR
            bridge?.Dispose();
            bridge = null;
#endif
        }
    }
}
