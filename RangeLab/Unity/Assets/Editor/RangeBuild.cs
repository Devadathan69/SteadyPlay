using System;
using System.IO;
using UnityEditor;
using UnityEditor.Build;
using UnityEditor.Build.Reporting;
using UnityEditor.SceneManagement;
using UnityEngine;
using UnityEngine.Rendering;
using UnityEngine.Rendering.Universal;

namespace RangeLab
{
    public static class RangeBuild
    {
        const string Generated = "Assets/RangeLab/Generated";
        const string ScenePath = Generated + "/RangeLab.unity";
        const string Manifest = "Assets/Plugins/Android/AndroidManifest.xml";

        [MenuItem("Range Lab/Switch to Android")]
        public static void SwitchToAndroid()
        {
            if (EditorUserBuildSettings.activeBuildTarget == BuildTarget.Android) return;
            if (!EditorUserBuildSettings.SwitchActiveBuildTarget(BuildTargetGroup.Android, BuildTarget.Android))
                throw new BuildFailedException("Android support is required. See Build Profiles.");
        }

        [MenuItem("Range Lab/Prepare")]
        public static void Prepare()
        {
            if (EditorApplication.isPlayingOrWillChangePlaymode)
                throw new BuildFailedException("Exit Play mode before preparing Range Lab.");
            if (!Application.isBatchMode && !EditorSceneManager.SaveCurrentModifiedScenesIfUserWantsTo())
                throw new OperationCanceledException("Range Lab setup cancelled.");

            if (!AssetDatabase.IsValidFolder(Generated))
                AssetDatabase.CreateFolder("Assets/RangeLab", "Generated");
            if (!AssetDatabase.IsValidFolder(Generated + "/Resources"))
                AssetDatabase.CreateFolder(Generated, "Resources");
            ConfigureAndroid();
            ConfigureRenderer();
            InstallLauncherIcon();

            var scene = EditorSceneManager.NewScene(NewSceneSetup.EmptyScene, NewSceneMode.Single);
            new GameObject("Range Lab").AddComponent<RangeHost>();
            if (!EditorSceneManager.SaveScene(scene, ScenePath))
                throw new BuildFailedException("Could not save " + ScenePath);
            EditorBuildSettings.scenes = new[] { new EditorBuildSettingsScene(ScenePath, true) };
            AssetDatabase.SaveAssets();
        }

        // Invoke with -buildTarget Android -executeMethod RangeLab.RangeBuild.Build.
        // The shared demo key stays outside Unity. The packaging script signs both APKs.
        [MenuItem("Range Lab/Build Android APK")]
        public static void Build()
        {
            if (EditorUserBuildSettings.activeBuildTarget != BuildTarget.Android)
                throw new BuildFailedException("Select Android in Build Profiles or pass -buildTarget Android.");
            if (!File.Exists(Manifest))
                throw new BuildFailedException("Range Lab needs its companion permission and package query in " + Manifest);
            foreach (var jar in new[] { "core.jar", "gamebridge.jar" })
                if (!File.Exists("Assets/Plugins/Android/" + jar))
                    throw new BuildFailedException("Run :gamebridge:unityPlugins before building.");
            Prepare();
            string output = Environment.GetEnvironmentVariable("RANGELAB_APK");
            if (string.IsNullOrWhiteSpace(output))
                output = Path.Combine(Application.dataPath, "../../Builds/Range-Lab-Unity-unsigned.apk");
            output = Path.GetFullPath(output);
            Directory.CreateDirectory(Path.GetDirectoryName(output));
            var report = BuildPipeline.BuildPlayer(new BuildPlayerOptions
            {
                scenes = new[] { ScenePath },
                locationPathName = output,
                target = BuildTarget.Android,
                options = BuildOptions.None
            });
            if (report.summary.result != BuildResult.Succeeded || !File.Exists(output))
                throw new BuildFailedException($"Range Lab build {report.summary.result} with {report.summary.totalErrors} errors.");
            Debug.Log($"Range Lab built at {output} ({report.summary.totalSize} bytes).");
        }

        static void ConfigureAndroid()
        {
            var android = NamedBuildTarget.Android;
            PlayerSettings.companyName = "Team Arrakis";
            PlayerSettings.productName = "Range Lab";
            PlayerSettings.bundleVersion = "0.4.0-urp-demo";
            PlayerSettings.Android.bundleVersionCode = 6;
            PlayerSettings.SetApplicationIdentifier(android, "dev.steadyplay.rangelab");
            PlayerSettings.SetScriptingBackend(android, ScriptingImplementation.IL2CPP);
            PlayerSettings.Android.applicationEntry = AndroidApplicationEntry.Activity;
            PlayerSettings.Android.targetArchitectures = AndroidArchitecture.ARM64;
            PlayerSettings.Android.minSdkVersion = AndroidSdkVersions.AndroidApiLevel26;
            PlayerSettings.Android.targetSdkVersion = AndroidSdkVersions.AndroidApiLevel36;
            PlayerSettings.defaultInterfaceOrientation = UIOrientation.LandscapeLeft;
            PlayerSettings.runInBackground = false;
            PlayerSettings.Android.runWithoutFocus = false;
            PlayerSettings.Android.forceInternetPermission = false;
            PlayerSettings.Android.forceSDCardPermission = false;
            PlayerSettings.Android.useCustomKeystore = false;
            PlayerSettings.Android.splitApplicationBinary = false;
            PlayerSettings.Android.buildApkPerCpuArchitecture = false;
            EditorUserBuildSettings.exportAsGoogleAndroidProject = false;
            EditorUserBuildSettings.buildAppBundle = false;
            EditorUserBuildSettings.development = false;

            // Unity 6000.3 has no public active input handler setter. Keep the
            // legacy touch API enabled and use the game's own activity manifest.
            var settings = new SerializedObject(AssetDatabase.LoadAllAssetsAtPath("ProjectSettings/ProjectSettings.asset")[0]);
            settings.FindProperty("activeInputHandler").intValue = 0;
            settings.FindProperty("overrideDefaultApplicationIdentifier").boolValue = true;
            settings.FindProperty("useCustomMainManifest").boolValue = File.Exists(Manifest);
            settings.FindProperty("useCustomProguardFile").boolValue = File.Exists("Assets/Plugins/Android/proguard-user.txt");
            settings.ApplyModifiedPropertiesWithoutUndo();
        }

        static void ConfigureRenderer()
        {
            const string rendererPath = Generated + "/BayForward.asset";
            const string pipelinePath = Generated + "/BayPipeline.asset";
            var renderer = AssetDatabase.LoadAssetAtPath<UniversalRendererData>(rendererPath);
            if (!renderer)
            {
                renderer = ScriptableObject.CreateInstance<UniversalRendererData>();
                AssetDatabase.CreateAsset(renderer, rendererPath);
            }
            renderer.renderingMode = RenderingMode.Forward;
            renderer.postProcessData = AssetDatabase.LoadAssetAtPath<PostProcessData>(
                "Packages/com.unity.render-pipelines.universal/Runtime/Data/PostProcessData.asset");
            EditorUtility.SetDirty(renderer);

            var pipeline = AssetDatabase.LoadAssetAtPath<UniversalRenderPipelineAsset>(pipelinePath);
            if (!pipeline)
            {
                pipeline = UniversalRenderPipelineAsset.Create(renderer);
                AssetDatabase.CreateAsset(pipeline, pipelinePath);
            }
            else
            {
                // Restore the reference if a generated renderer was deleted.
                var settings = new SerializedObject(pipeline);
                var data = settings.FindProperty("m_RendererDataList");
                data.arraySize = 1;
                data.GetArrayElementAtIndex(0).objectReferenceValue = renderer;
                settings.FindProperty("m_DefaultRendererIndex").intValue = 0;
                settings.ApplyModifiedPropertiesWithoutUndo();
            }
            pipeline.supportsHDR = false;
            pipeline.supportsCameraDepthTexture = false;
            pipeline.supportsCameraOpaqueTexture = false;
            pipeline.msaaSampleCount = 2;
            pipeline.shadowDistance = 0f;
            pipeline.useSRPBatcher = true;
            EditorUtility.SetDirty(pipeline);
            GraphicsSettings.defaultRenderPipeline = pipeline;
            int previous = QualitySettings.GetQualityLevel();
            try
            {
                for (int i = 0; i < QualitySettings.names.Length; i++)
                {
                    QualitySettings.SetQualityLevel(i, false);
                    QualitySettings.renderPipeline = pipeline;
                }
            }
            finally { QualitySettings.SetQualityLevel(previous, false); }

            // Runtime geometry calls Shader.Find. Resource references retain the
            // two shader families without forcing every URP variant into the APK.
            KeepMaterial("Lit");
            KeepMaterial("Unlit");
        }

        static void KeepMaterial(string name)
        {
            string path = Generated + "/Resources/Bay" + name + ".mat";
            var shader = Shader.Find("Universal Render Pipeline/" + name);
            if (!shader) throw new BuildFailedException("Missing URP shader " + name);
            var material = AssetDatabase.LoadAssetAtPath<Material>(path);
            if (!material) AssetDatabase.CreateAsset(new Material(shader), path);
            else if (material.shader != shader)
            {
                material.shader = shader;
                EditorUtility.SetDirty(material);
            }
        }

        static void InstallLauncherIcon()
        {
            const int size = 512;
            var background = new Color32[size * size];
            var foreground = new Color32[size * size];
            var flat = new Color32[size * size];
            for (int i = 0; i < flat.Length; i++)
            {
                float x = Mathf.Abs((i % size + .5f) / size - .5f);
                float y = Mathf.Abs((i / size + .5f) / size - .5f);
                float r = Mathf.Sqrt(x * x + y * y);
                background[i] = Color.Lerp(new Color32(13, 51, 71, 255), new Color32(5, 13, 26, 255), 2f * r);
                if (Mathf.Min(x, y) > .043f && Mathf.Abs(r - .212f) < .023f)
                    foreground[i] = new Color32(47, 233, 244, 255);
                if (Mathf.Min(x, y) < .018f && r > .14f && r < .29f)
                    foreground[i] = new Color32(235, 253, 255, 255);
                if (x + y < .104f) foreground[i] = new Color32(255, 125, 48, 255);
                flat[i] = foreground[i].a == 0 ? background[i] : foreground[i];
            }
            var icon = IconTexture("Reticle", flat, size);
            var back = IconTexture("ReticleBack", background, size);
            var front = IconTexture("ReticleFront", foreground, size);
            PlayerSettings.SetIcons(NamedBuildTarget.Unknown, new[] { icon }, IconKind.Any);
            var android = NamedBuildTarget.Android;
            foreach (var kind in PlayerSettings.GetSupportedIconKinds(android))
            {
                var slots = PlayerSettings.GetPlatformIcons(android, kind);
                foreach (var slot in slots)
                {
                    if (slot.maxLayerCount >= 2) slot.SetTextures(back, front);
                    else slot.SetTexture(icon, 0);
                }
                PlayerSettings.SetPlatformIcons(android, kind, slots);
            }
        }

        static Texture2D IconTexture(string name, Color32[] pixels, int size)
        {
            string path = Generated + "/" + name + ".png";
            var texture = new Texture2D(size, size, TextureFormat.RGBA32, false);
            texture.SetPixels32(pixels);
            texture.Apply();
            File.WriteAllBytes(path, texture.EncodeToPNG());
            UnityEngine.Object.DestroyImmediate(texture);
            AssetDatabase.ImportAsset(path, ImportAssetOptions.ForceSynchronousImport);
            var importer = (TextureImporter)AssetImporter.GetAtPath(path);
            importer.mipmapEnabled = false;
            importer.textureCompression = TextureImporterCompression.Uncompressed;
            importer.alphaIsTransparency = true;
            importer.SaveAndReimport();
            return AssetDatabase.LoadAssetAtPath<Texture2D>(path);
        }
    }
}
