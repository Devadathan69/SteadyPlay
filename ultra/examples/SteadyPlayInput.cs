// Optional host adapter. Copy into a cooperating Unity project with :ultra and :core installed.
using UnityEngine;

public sealed class SteadyPlayInput : MonoBehaviour
{
    public Vector2 Stick { get; private set; }
#if UNITY_ANDROID && !UNITY_EDITOR
    AndroidJavaClass bridge;
    int saved;

    void OnEnable()
    {
        saved = Application.targetFrameRate;
        bridge = new AndroidJavaClass("dev.steadyplay.ultra.UnityInput");
    }

    void Update()
    {
        int fps = bridge.CallStatic<int>("targetFps");
        if (fps > 0 && fps != Application.targetFrameRate) Application.targetFrameRate = fps;
        long bits = bridge.CallStatic<long>("axes");
        Stick = new Vector2(System.BitConverter.Int32BitsToSingle((int)(bits >> 32)),
                           -System.BitConverter.Int32BitsToSingle(unchecked((int)bits)));
    }

    void OnDisable()
    {
        Application.targetFrameRate = saved;
        Stick = Vector2.zero;
        bridge?.Dispose();
    }
#endif
}
