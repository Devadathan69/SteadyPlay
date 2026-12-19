// Team Arrakis | Range Lab - procedural modular training bay | CC0-1.0
using System.Collections.Generic;
using UnityEngine;
using UnityEngine.Rendering;
using static UnityEngine.Vector3;

namespace RangeLab
{
    /// <summary>
    /// A six-metre training lane with a 1.72 m aperture and one right turn.
    /// All coordinates are in metres. Build on a unit-scale object at the origin.
    /// Geometry and shot occluders are static. Only the projector faces animate.
    /// </summary>
    public sealed class Arena : MonoBehaviour
    {
        const int Black=0, Ink=1, Slate=2, Grey=3, Steel=4, Ceramic=5, Chalk=6,
                  Orange=7, Amber=8, Cyan=9, Frost=10, Teal=11, White=12,
                  Deck=13, DarkDeck=14, Glass=15;
        static readonly BayPlane Floor=new BayPlane(zero,right,forward);
        static readonly BayPlane Roof=new BayPlane(new Vector3(0,4.6f,0),left,forward);
        static readonly int Tint=Shader.PropertyToID("_BaseColor");

        sealed class Target
        {
            public BoxCollider collider;
            public MeshRenderer display;
            public float hitAt = -100;
            public Vector3 normal;
        }
        readonly List<Target> targets=new List<Target>();
        readonly List<Object> resources=new List<Object>();
        readonly MaterialPropertyBlock tintBlock=new MaterialPropertyBlock();
        BayBatch shell,lamps,spill;
        Mesh projection;
        Material beam;
        bool built;

        T Own<T>(T item) where T:Object
        {
            resources.Add(item);
            return item;
        }

        Material Finish(string label,Texture texture,bool lit=false,bool add=false)
        {
            var shader=Shader.Find(lit ? "Universal Render Pipeline/Lit" : "Universal Render Pipeline/Unlit");
            if(!shader) throw new System.InvalidOperationException("Range Lab requires URP Lit and Unlit in the player.");
            var m=Own(new Material(shader) { name=label });
            m.SetTexture("_BaseMap",texture);
            m.SetColor(Tint,Color.white);
            if(lit)
            {
                m.SetFloat("_Metallic",.12f);
                m.SetFloat("_Smoothness",.39f);
            }
            if(add)
            {
                // Additive colour with a black texture border. No dependence on alpha clipping.
                m.SetOverrideTag("RenderType","Transparent");
                m.SetFloat("_Surface",1);
                m.SetFloat("_SrcBlend",(float)BlendMode.One);
                m.SetFloat("_DstBlend",(float)BlendMode.One);
                m.SetFloat("_SrcBlendAlpha",(float)BlendMode.Zero);
                m.SetFloat("_DstBlendAlpha",(float)BlendMode.One);
                m.SetFloat("_ZWrite",0);
                m.renderQueue=(int)RenderQueue.Transparent;
            }
            return m;
        }

        MeshRenderer Draw(string label,Mesh mesh,Material finish)
        {
            var g=new GameObject(label);
            g.transform.SetParent(transform,false);
            g.AddComponent<MeshFilter>().sharedMesh=mesh;
            var r=g.AddComponent<MeshRenderer>();
            r.sharedMaterial=finish;
            r.shadowCastingMode=ShadowCastingMode.Off;
            r.receiveShadows=false;
            r.lightProbeUsage=LightProbeUsage.Off;
            r.reflectionProbeUsage=ReflectionProbeUsage.Off;
            return r;
        }

        public void Build()
        {
            if(built) return;
            built=true;
            shell=new BayBatch(); lamps=new BayBatch(); spill=new BayBatch();
            var atlas=Own(BayFinish.Atlas());
            var projector=new BayBatch();
            projector.Rect(new BayPlane(zero,right,up),0,0,1,1,0,-1);
            projection=Own(projector.Bake("Unit projector face"));
            beam=Finish("Holographic projector",Own(BayFinish.Projector()),false,true);
            Geometry();
            Draw("Modular shell",Own(shell.Bake("Cladding, deck and trim")),Finish("Baked enamel",atlas,true));
            Draw("Inset lights",Own(lamps.Bake("Lane lights and signage")),Finish("Self-lit details",atlas));
            Draw("Light spill",Own(spill.Bake("Light pools")),Finish("Cyan pools",Own(BayFinish.Halo()),false,true));
            shell=null; lamps=null; spill=null;
            LightRig();
            ResetTargets();
        }

        void LightRig()
        {
            RenderSettings.ambientMode=AmbientMode.Trilight;
            RenderSettings.ambientSkyColor=new Color(.83f,.9f,1f);
            RenderSettings.ambientEquatorColor=new Color(.62f,.7f,.78f);
            RenderSettings.ambientGroundColor=new Color(.43f,.48f,.57f);
            var sun=new GameObject("Softbox / overhead key");
            sun.transform.SetParent(transform,false);
            sun.transform.localRotation=Quaternion.Euler(54,32,0);
            var key=sun.AddComponent<Light>();
            key.type=LightType.Directional;
            key.shadows=LightShadows.None;
            key.intensity=1.38f;
            key.color=new Color(1,.964f,.934f);
            RenderSettings.sun=key;
        }

        // Root-space static boxes bound all projectile paths, including shots
        // grazing a door reveal. The independent movement solver owns walking.
        void Block(float x,float y,float z,float w,float h,float length)
        {
            var box=gameObject.AddComponent<BoxCollider>();
            box.center=new Vector3(x,y,z);
            box.size=new Vector3(w,h,length);
        }

        void Geometry()
        {
            Block(6,-.1f,6.5f,18,.2f,17);
            Block(6,4.7f,6.5f,18,.2f,17);
            Block(0,2.3f,-2.1f,6,4.6f,.2f);
            Block(-3.1f,2.3f,6.5f,.2f,4.6f,17);
            Block(3.1f,2.3f,3.5f,.2f,4.6f,11);
            Block(6,2.3f,15.1f,18,4.6f,.2f);
            Block(9,2.3f,8.9f,12,4.6f,.2f);
            Block(15.1f,2.3f,12,.2f,4.6f,6);
            for(int sign=-1;sign<=1;sign+=2) Block(1.93f*sign,2.3f,6,2.14f,4.6f,.4f);
            Block(0,3.6f,6,1.72f,2,.4f);

            Runway(0,6.5f,6,17,3,8);
            Runway(9,12,12,6,6,3);
            DeckMarks();
            Wall(new BayPlane(new Vector3(-3,0,6.5f),forward,up),17,6);
            Wall(new BayPlane(new Vector3(3,0,3.5f),back,up),11,4);
            Wall(new BayPlane(new Vector3(0,0,-2),left,up),6,2);
            Wall(new BayPlane(new Vector3(9,0,9),left,up),12,4);
            var end=new BayPlane(new Vector3(6,0,15),right,up);
            var east=new BayPlane(new Vector3(15,0,12),back,up);
            Wall(end,18,6); Wall(east,6,2);
            Door(new BayPlane(new Vector3(0,0,5.8f),right,up),false);
            Door(new BayPlane(new Vector3(0,0,6.2f),left,up),true);
            // Interior returns at the sides and lintel of the doorway.
            for(int s=-1;s<=1;s+=2)
            {
                var jamb=new BayPlane(new Vector3(.86f*s,0,6),-s*forward,up);
                shell.Rect(jamb,0,1.3f,.4f,2.6f,0,Ink);
                lamps.Rect(jamb,0,1.3f,.06f,2.56f,.003f,Cyan);
            }
            shell.Rect(new BayPlane(new Vector3(0,2.6f,6),left,forward),0,0,1.72f,.4f,0,Ink);

            // Painted direction strip on the wall at the far end of the first lane.
            var turn=end.Offset(-6,3.21f,.145f);
            shell.Plate(turn,0,0,5.2f,1.11f,0,.06f,.12f,Black,Steel);
            Number(turn,-1.65f,0,.56f,.075f,2,White);
            for(int i=0;i<4;i++) Chevron(turn,-.64f+.772f*i,0,.60f,.65f,.077f,Amber,true);
            var finish=east.Offset(0,3.22f,.145f);
            shell.Plate(finish,0,0,3.6f,1.1f,0,.06f,.12f,Black,Steel);
            Number(finish,0,0,.60f,.073f,3,Cyan);
            for(int i=-1;i<=1;i+=2) lamps.Rect(finish,1.08f*i,0,.74f,.058f,.074f,Frost);
            AddTarget(end,-6,1.62f,.66f);
            AddTarget(east,-1.83f,2.00f,.49f);
            AddTarget(east,0,1.62f,.63f);
            AddTarget(east,1.83f,1.45f,.49f);
            AddTarget(end,3.04f,1.80f,.54f);
        }

        void Runway(float x,float z,float w,float h,int countX,int countZ)
        {
            shell.Rect(Floor,x,z,w,h,-.037f,Black);
            shell.Rect(Roof,-x,z,w,h,-.023f,Ink);
            float sw=w/countX,sh=h/countZ;
            for(int i=0;i<countX;i++) for(int j=0;j<countZ;j++)
            {
                float u=x-w*.5f+(i+.5f)*sw;
                float v=z-h*.5f+(j+.5f)*sh;
                bool main=(countX==3 ? i : j)==1;
                shell.Plate(Floor,u,v,sw-.012f,sh-.012f,-.037f,.037f,.05f,main?Deck:DarkDeck,Slate);
                for(int b=-1;b<=1;b+=2)
                {
                    shell.Rect(Floor,u+b*(sw*.5f-.11f),v-sh*.5f+.11f,.075f,.027f,.002f,Black);
                    shell.Rect(Floor,u+b*(sw*.5f-.11f),v+sh*.5f-.11f,.075f,.027f,.002f,Black);
                }
                shell.Plate(Roof,-u,v,sw-.028f,sh-.028f,-.022f,.085f,.18f,main?Grey:Slate,Grey);
                if(main)
                {
                    // Recessed ceiling glass with a cool perimeter and crossbars.
                    lamps.Rect(Roof,-u,v,sw-.19f,sh-.19f,.074f,Teal);
                    lamps.Rect(Roof,-u,v,sw-.27f,sh-.27f,.079f,Frost);
                    for(int q=-1;q<=1;q++)
                        shell.Rect(Roof,-u+q*.44f,v,.034f,sh-.25f,.085f,Steel);
                    spill.Rect(Floor,u,v,sw*1.58f,sh*1.35f,.007f,-1);
                }
                else
                {
                    shell.Rect(Roof,-u,v,sw*.78f,sh*.67f,.071f,Ink);
                    lamps.Rect(Roof,-u,v,sw*.66f,.073f,.082f,White);
                    for(int q=-1;q<=1;q+=2)
                        shell.Rect(Roof,-u,v+q*.39f,sw*.69f,.093f,.081f,Grey);
                }
            }
        }

        void DeckMarks()
        {
            var east=new BayPlane(new Vector3(0,0,12),back,right);
            for(int s=-1;s<=1;s+=2)
            {
                // Lines turn an exact square corner, staying inside the portal.
                float far=12+.61f*s;
                float start=-s*.61f;
                shell.Rect(Floor,start,(far-1.9f)*.5f,.125f,far+1.9f,.003f,Black);
                shell.Rect(Floor,(start+14.88f)*.5f,far,14.88f-start,.125f,.003f,Black);
                lamps.Rect(Floor,start,(far-1.9f)*.5f,.048f,far+1.9f,.005f,Cyan);
                lamps.Rect(Floor,(start+14.88f)*.5f,far,14.88f-start,.048f,.005f,Cyan);
                for(int j=0;j<15;j++)
                {
                    lamps.Rect(Floor,s*1.37f,j*.72f,.04f,.29f,.005f,Steel);
                    lamps.Rect(east,s*1.37f,2.4f+j*.76f,.04f,.29f,.005f,Steel);
                }
                for(int j=0;j<2;j++)
                {
                    shell.Rect(Floor,s*1.08f,5.15f+j*.11f,.65f,.061f,.005f,Chalk);
                    shell.Rect(Floor,s*1.08f,6.78f+j*.11f,.65f,.061f,.005f,Chalk);
                }
            }
            for(int k=0;k<3;k++)
            {
                Chevron(Floor,0,3.17f+k*.47f,.76f,.41f,.005f,White,false);
                Chevron(Floor,0,8.7f+k*.47f,.76f,.41f,.005f,White,false);
                Chevron(east,0,1.3f+k*.47f,.76f,.41f,.005f,Amber,false);
                Chevron(east,0,8.5f+k*.47f,.76f,.41f,.005f,White,false);
            }
            shell.Rect(Floor,0,6,1.71f,.38f,.004f,Ink);
            for(int i=-7;i<=7;i++)
                lamps.Rect(Floor,.101f*i,6,.044f,.20f,.006f,Amber);
        }

        void Wall(BayPlane f,float width,int count)
        {
            shell.Rect(f,0,2.3f,width,4.6f,0,Black);
            float span=width/count;
            for(int i=0;i<count;i++)
            {
                float x=-width*.5f+span*(i+.5f);
                var b=f.Offset(x,0,0);
                shell.Plate(b,0,.28f,span-.04f,.54f,0,.102f,.045f,Slate,Grey);
                shell.Plate(b,0,1.83f,span-.073f,2.39f,0,.07f,.16f,Steel,Grey);
                shell.Plate(b,0,1.94f,span-.22f,2.015f,.07f,.026f,.14f,i%3==1?Chalk:Ceramic,Steel);
                shell.Plate(b,0,3.54f,span-.065f,.88f,0,.10f,.112f,Slate,Grey);
                shell.Rect(b,0,4.34f,span-.08f,.59f,.058f,Ink);
                shell.Rect(b,0,4.29f,span*.86f,.19f,.061f,Black);
                lamps.Rect(b,0,4.29f,span*.72f,.083f,.065f,Frost);
                shell.Rect(b,0,.75f,span-.19f,.11f,.077f,Ink);
                shell.Rect(b,0,.30f,span-.31f,.21f,.11f,Ink);
                lamps.Rect(b,0,.30f,span-.47f,.034f,.114f,Cyan);
                spill.Rect(b,0,.30f,span*1.05f,.63f,.118f,-1);
                spill.Rect(Floor,b.p.x+b.n.x*.08f,b.p.z+b.n.z*.08f,
                   Mathf.Abs(b.n.x)>.5f?1.5f:span,Mathf.Abs(b.n.x)>.5f?span:1.5f,.009f,-1);
                // Recessed utility hatch, louvres and one warning yellow plate.
                shell.Rect(b,0,3.54f,span-.48f,.56f,.104f,Black);
                for(int j=-2;j<=2;j++) shell.Rect(b,0,3.54f+.092f*j,span-.59f,.042f,.108f,Grey);
                shell.Rect(b,-span*.29f,1.2f,.42f,.092f,.103f,Slate);
                for(int j=-1;j<=1;j++) shell.Rect(b,j*.082f-span*.29f,1.2f,.024f,.056f,.108f,Chalk);
                shell.Rect(b,span*.34f,2.67f,.34f,.123f,.105f,Orange);
                shell.Rect(b,span*.34f,2.555f,.34f,.025f,.105f,Ink);
                for(int j=-1;j<=1;j+=2)
                {
                    shell.Plate(b,j*(span*.5f-.1f),2.23f,.149f,3.38f,.035f,.089f,.06f,Slate,Ink);
                    lamps.Rect(b,j*(span*.5f-.1f),2.02f,.032f,.835f,.128f,White);
                    shell.Rect(b,j*(span*.5f-.10f),1.29f,.084f,.4f,.128f,Orange);
                }
            }
        }

        void Door(BayPlane f,bool rear)
        {
            shell.Rect(f,0,3.6f,6,2,0,Ink);
            shell.Plate(f,0,3.72f,5.78f,1.59f,0,.058f,.17f,Slate,Grey);
            shell.Plate(f,0,3.59f,2.06f,1.13f,.06f,.051f,.135f,Black,Steel);
            Number(f,0,3.6f,.70f,.124f,1,Frost);
            shell.Rect(f,0,2.78f,2.06f,.31f,.011f,Black);
            lamps.Rect(f,0,2.70f,1.86f,.077f,.03f,Amber);
            for(int s=-1;s<=1;s+=2)
            {
                var p=f.Offset(s*1.93f,0,0);
                shell.Rect(p,0,1.3f,2.14f,2.6f,0,Ink);
                shell.Plate(p,0,1.62f,2.02f,2.53f,0,.065f,.14f,Ceramic,Steel);
                shell.Plate(p,0,.32f,2.03f,.558f,0,.084f,.048f,Slate,Grey);
                shell.Rect(p,-s*.92f,1.49f,.22f,2.81f,.073f,Black);
                lamps.Rect(p,-s*.971f,1.39f,.058f,2.64f,.084f,Cyan);
                spill.Rect(p,-s*.97f,1.41f,.65f,3.73f,.089f,-1);
                shell.Rect(p,-s*.797f,1.49f,.11f,2.71f,.076f,Orange);
                shell.Rect(p,0,.737f,1.32f,.18f,.073f,Ink);
                for(int j=-3;j<=3;j++)
                {
                    float x=j*.17f;
                    lamps.Quad(p.At(x-.091f,.65f,.078f),p.At(x-.009f,.82f,.078f),
                               p.At(x+.089f,.82f,.078f),p.At(x+.007f,.65f,.078f),Amber);
                }
                for(int j=-1;j<=1;j++)
                    lamps.Rect(p,j*.195f,3.53f,.114f,.31f,.064f,j==0?Cyan:Teal);
                if(!rear) AddTarget(p,0,1.78f,.48f);
                else shell.Rect(p,0,1.83f,.82f,.098f,.079f,Orange);
            }
        }

        void Chevron(BayPlane f,float x,float y,float w,float h,float z,int ink,bool horizontal)
        {
            Vector3 At(float u,float v) => horizontal ? f.At(x+v*w,y-u*h,z) : f.At(x+u*w,y+v*h,z);
            lamps.Quad(At(-.5f,-.5f),At(-.5f,-.13f),At(0,.5f),At(0,.13f),ink);
            lamps.Quad(At(0,.13f),At(0,.5f),At(.5f,-.13f),At(.5f,-.5f),ink);
        }

        // Industrial stencil numerals. Order is top, right pair, base, left pair, centre.
        void Number(BayPlane f,float x,float y,float h,float z,int digit,int colour)
        {
            for(int q=0;q<2;q++)
            {
                float u=x+(q-.5f)*h*.82f;
                int mask=q==0?63:digit==1?6:digit==2?91:79;
                for(int i=0;i<7;i++)
                {
                    if((mask&(1<<i))==0)continue;
                    bool across=i%3==0;
                    float vx=across ? 0 : (i<3?.268f:-.268f);
                    float vy=across ? (i==0?.445f:i==3?-.445f:0) : (i==1||i==5?.223f:-.223f);
                    if(q==1 && digit==1) vx=0;
                    lamps.Rect(f,u+vx*h,y+vy*h,(across?.49f:.102f)*h,(across?.105f:.339f)*h,z,colour);
                }
            }
        }

        void AddTarget(BayPlane f,float x,float y,float radius)
        {
            float d=radius*2;
            var basePlate=f.Offset(x,y,.137f);
            shell.Plate(basePlate,0,0,d*1.17f,d*1.17f,0,.041f,d*.27f,Slate,Black);
            shell.Plate(basePlate,0,0,d*1.084f,d*1.084f,.042f,.025f,d*.285f,Black,Steel);
            var center=basePlate.At(0,0,.079f);
            var face=Draw("Projector "+(targets.Count+1).ToString("00"),projection,beam);
            face.transform.localPosition=center;
            face.transform.localRotation=Quaternion.LookRotation(-f.n,f.v);
            face.transform.localScale=new Vector3(d,d,1);
            var box=face.gameObject.AddComponent<BoxCollider>();
            box.size=new Vector3(.92f,.92f,.015f);
            targets.Add(new Target { display=face,collider=box,normal=f.n });
        }

        /// <summary>Only the caller's exact view ray can score. Walls stop rays.</summary>
        public bool Shoot(Ray ray)
        {
            if(!built || !Physics.Raycast(ray,out RaycastHit hit,64f,Physics.DefaultRaycastLayers,QueryTriggerInteraction.Ignore))
                return false;
            foreach(var target in targets)
            {
                if(hit.collider!=target.collider || Vector3.Dot(ray.direction,transform.TransformDirection(target.normal))>=0) continue;
                var local=target.display.transform.InverseTransformPoint(hit.point);
                if(local.x*local.x+local.y*local.y>.452f*.452f) return false;
                target.hitAt=Time.unscaledTime;
                Colour(target,Color.white);
                return true;
            }
            return false;
        }

        void Colour(Target target,Color colour)
        {
            tintBlock.SetColor(Tint,colour);
            target.display.SetPropertyBlock(tintBlock);
        }

        static readonly Color Waiting=new Color(1f,.238f,.385f);
        static readonly Color Confirm=new Color(.53f,1f,.32f);
        public void ResetTargets()
        {
            foreach(var target in targets)
            {
                target.hitAt=-100;
                Colour(target,Waiting);
            }
        }

        void Update()
        {
            float now=Time.unscaledTime;
            for(int i=0;i<targets.Count;i++)
            {
                var target=targets[i];
                float age=now-target.hitAt;
                float glow=.94f+.06f*Mathf.Sin(now*2.52f+i);
                var standby=new Color(Waiting.r*glow,Waiting.g*glow,Waiting.b*glow);
                Colour(target,age<.10f ? Color.Lerp(Color.white,Confirm,age*10) :
                    age<.50f ? Color.Lerp(Confirm,standby,Mathf.SmoothStep(0,1,(age-.22f)/.28f)) : standby);
            }
        }

        void OnDestroy()
        {
            foreach(var asset in resources) if(asset) Destroy(asset);
            resources.Clear();
        }
    }
}
