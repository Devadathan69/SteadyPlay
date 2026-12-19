#if UNITY_ANDROID
using System.IO;
using UnityEditor.Android;

namespace RangeLab
{
    // Declare the SDK's only runtime dependency as a Gradle module so AndroidX and
    // Unity can resolve one stdlib together. Never patch the installed editor.
    public sealed class RangePlugins : IPostGenerateGradleAndroidProject
    {
        public int callbackOrder => 100;
        public void OnPostGenerateGradleAndroidProject(string path)
        {
            string script = Path.Combine(path,"build.gradle");
            const string kotlin = "org.jetbrains.kotlin:kotlin-stdlib:2.2.20";
            if (!File.ReadAllText(script).Contains(kotlin))
                File.AppendAllText(script, "\ndependencies { implementation '" + kotlin + "' }\n");
        }
    }
}
#endif
