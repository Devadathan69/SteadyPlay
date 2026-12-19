// Team Arrakis | Range Lab modular bay kit and procedural finishes | CC0-1.0
using System.Collections.Generic;
using UnityEngine;
using UnityEngine.Rendering;

namespace RangeLab
{
    // Each wall, ceiling and deck is expressed as a local drawing plane.
    // Positive depth is towards the room, U is right, V is up on that face.
    internal readonly struct BayPlane
    {
        public readonly Vector3 p, u, v, n;
        public BayPlane(Vector3 origin, Vector3 right, Vector3 up)
        {
            p = origin; u = right; v = up; n = Vector3.Cross(up, right);
        }
        public Vector3 At(float x, float y, float z) => p + x * u + y * v + z * n;
        public BayPlane Offset(float x, float y, float z) => new BayPlane(At(x,y,z), u, v);
    }

    // Each material batch has one shared mesh. No renderer or game object per rivet.
    internal sealed class BayBatch
    {
        readonly List<Vector3> pos = new List<Vector3>();
        readonly List<Vector3> normal = new List<Vector3>();
        readonly List<Vector2> uv = new List<Vector2>();
        readonly List<int> indices = new List<int>();
        readonly Vector3[] outer = new Vector3[8], inner = new Vector3[8];
        readonly Vector2[] panelUv = new Vector2[8];

        // A negative swatch uses the whole texture (halo and target maps).
        static Vector2 Tex(int swatch,float x,float y)
        {
            if (swatch < 0) return new Vector2(x,y);
            const float border = .025f;
            return new Vector2((swatch % 4 + border + (1-2*border)*x)*.25f,
                               (swatch / 4 + border + (1-2*border)*y)*.25f);
        }
        void Put(Vector3 p,Vector3 n,Vector2 t)
        {
            pos.Add(p); normal.Add(n); uv.Add(t);
        }
        void Tri(int a,int b,int c)
        {
            indices.Add(a); indices.Add(b); indices.Add(c);
        }
        public void Quad(Vector3 a,Vector3 b,Vector3 c,Vector3 d,int m)
        {
            int k=pos.Count;
            var n=Vector3.Cross(b-a,c-a).normalized;
            Put(a,n,Tex(m,0,0)); Put(b,n,Tex(m,0,1));
            Put(c,n,Tex(m,1,1)); Put(d,n,Tex(m,1,0));
            Tri(k,k+1,k+2); Tri(k,k+2,k+3);
        }
        public void Rect(BayPlane f,float x,float y,float w,float h,float z,int m)
        {
            x-=w*.5f; y-=h*.5f;
            Quad(f.At(x,y,z),f.At(x,y+h,z),f.At(x+w,y+h,z),f.At(x+w,y,z),m);
        }
        static void Octagon(BayPlane f,Vector3[] points,float x,float y,float w,float h,float z,float cut)
        {
            float l=x-.5f*w,r=x+.5f*w,b=y-.5f*h,t=y+.5f*h;
            float s=Mathf.Min(cut,Mathf.Min(w,h)*.44f);
            points[0]=f.At(l+s,b,z); points[1]=f.At(l,b+s,z);
            points[2]=f.At(l,t-s,z); points[3]=f.At(l+s,t,z);
            points[4]=f.At(r-s,t,z); points[5]=f.At(r,t-s,z);
            points[6]=f.At(r,b+s,z); points[7]=f.At(r-s,b,z);
        }
        public void Plate(BayPlane f,float x,float y,float w,float h,float back,float thickness,
                          float cut,int face,int edge)
        {
            float inset=Mathf.Min(.38f*thickness,.16f*Mathf.Min(w,h));
            float top=back+thickness;
            Octagon(f,outer,x,y,w,h,back,cut);
            Octagon(f,inner,x,y,w-2*inset,h-2*inset,top,cut*.88f);
            var center=f.At(x,y,top);
            for (int i=0;i<8;i++)
            {
                var d=inner[i]-center;
                panelUv[i]=Tex(face,.5f+Vector3.Dot(d,f.u)/w,.5f+Vector3.Dot(d,f.v)/h);
                int j=(i+1)%8;
                Quad(outer[i],outer[j],inner[j],inner[i],edge);
            }
            int k=pos.Count;
            Put(center,f.n,Tex(face,.5f,.5f));
            for (int i=0;i<8;i++) Put(inner[i],f.n,panelUv[i]);
            for (int i=0;i<8;i++) Tri(k,k+1+i,k+1+(i+1)%8);
        }
        public Mesh Bake(string label)
        {
            var mesh=new Mesh { name=label };
            if(pos.Count>65534) mesh.indexFormat=IndexFormat.UInt32;
            mesh.SetVertices(pos); mesh.SetNormals(normal); mesh.SetUVs(0,uv);
            mesh.SetTriangles(indices,0,true); mesh.UploadMeshData(true);
            return mesh;
        }
    }

    internal static class BayFinish
    {
        // Same sixteen swatches for shaded housings and unlit luminous inlays.
        static readonly uint[] Swatches={
            0x08121b,0x172836,0x334858,0x536974,
            0x8fa8b6,0xc7d6d8,0xf4f2e9,0xed6124,
            0xffb337,0x26f0fc,0xc2fbff,0x197a95,
            0xf7fbff,0x526775,0x324956,0x163642
        };
        static Color32 RGB(uint c,float value)
        {
            return new Color32((byte)Mathf.Min(255,(c>>16)*value),
                (byte)Mathf.Min(255,((c>>8)&255)*value),(byte)Mathf.Min(255,(c&255)*value),255);
        }
        static Texture2D Texture(string name,int size,Color32[] data)
        {
            var t=new Texture2D(size,size,TextureFormat.RGBA32,true,false) {
                name=name, wrapMode=TextureWrapMode.Clamp, filterMode=FilterMode.Trilinear, anisoLevel=2
            };
            t.SetPixels32(data); t.Apply(true,true);
            return t;
        }
        public static Texture2D Atlas()
        {
            const int n=512;
            var pixels=new Color32[n*n];
            var rng=new System.Random(0x4152);
            for(int y=0;y<n;y++) for(int x=0;x<n;x++)
            {
                int index=(x>>7)+4*(y>>7);
                float dx=((x&127)-63.5f)/64f,dy=((y&127)-63.5f)/64f;
                float r=Mathf.Max(Mathf.Abs(dx),Mathf.Abs(dy));
                float edge=Mathf.Clamp01((r-.79f)*5f);
                float grain=(float)rng.NextDouble()-.5f;
                float tone=1-.1f*edge+.037f*grain+.028f*dy;
                if(index==13||index==14)
                {
                    // Rolled deck: milled seams and a restrained grip pattern.
                    tone-=.06f*edge;
                    if(((x+y)&15)==0 || ((x-y)&15)==0) tone-=.055f;
                    if(Mathf.Abs(r-.88f)<.009f) tone-=.12f;
                }
                if(index==9||index==10||index==12) tone=1;
                pixels[y*n+x]=RGB(Swatches[index],tone);
            }
            return Texture("Bay 01 / powder coat and milled steel",n,pixels);
        }
        public static Texture2D Halo()
        {
            const int n=96;
            var pixels=new Color32[n*n];
            for(int i=0;i<pixels.Length;i++)
            {
                float x=((i%n)+.5f)/n*2-1,y=((i/n)+.5f)/n*2-1;
                float a=Mathf.Clamp01(1-x*x-y*y);
                pixels[i]=RGB(0x49c6f4,.69f*a*a*a);
            }
            return Texture("Soft cyan light spill",n,pixels);
        }
        public static Texture2D Projector()
        {
            const int n=384;
            var pixels=new Color32[n*n];
            for(int i=0;i<pixels.Length;i++)
            {
                float x=((i%n)+.5f)/n*2-1,y=((i/n)+.5f)/n*2-1;
                float r=Mathf.Sqrt(x*x+y*y);
                float a=Mathf.Atan2(y,x);
                float l=.22f*Mathf.Clamp01(1-r);
                if (r<.64f) l+=((i/n)%6==0) ? .04f : .16f;
                if(Mathf.Abs(r-.638f)<.024f || Mathf.Abs(r-.41f)<.014f) l=.97f;
                if(Mathf.Abs(r-.767f)<.045f && Mathf.Abs(Mathf.Sin(2*a))>.21f) l=1;
                if(r>.828f && r<.877f && Mathf.Sin(32*a)>.36f) l=.86f;
                if(Mathf.Min(Mathf.Abs(x),Mathf.Abs(y))<.031f && r>.52f && r<.904f) l=.97f;
                if(Mathf.Abs(x)+Mathf.Abs(y)<.205f) l=1;
                float flare=1-Mathf.Clamp01(Mathf.Abs(r-.70f)/.29f);
                l=Mathf.Clamp01(l+.21f*flare*flare);
                pixels[i]=RGB(0xffffff,l);
            }
            return Texture("Projector / reticle scan lines",n,pixels);
        }
    }
}
