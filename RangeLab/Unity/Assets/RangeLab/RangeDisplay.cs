using System;
using UnityEngine;

namespace RangeLab
{
    public sealed partial class RangeHost
    {
        Texture2D circle, ring;
        GUIStyle text;
        static readonly Color Ink = new Color32(9,19,30,239), Slate = new Color32(27,43,58,232),
                              White = new Color32(243,248,255,255), Muted = new Color32(181,198,213,255);
        static Texture2D Round(bool edge)
        {
            const int n = 192;
            var t = new Texture2D(n,n,TextureFormat.RGBA32,false) { wrapMode = TextureWrapMode.Clamp };
            Color32[] pixels = new Color32[n*n];
            for (int y=0; y<n; y++) for (int x=0; x<n; x++)
            {
                float d = new Vector2(x-95.5f,y-95.5f).magnitude;
                float alpha = Mathf.Clamp01(95.5f-d) * (edge ? Mathf.Clamp01(d-91) : 1);
                pixels[y*n+x] = new Color32(255,255,255,(byte)(255*alpha));
            }
            t.SetPixels32(pixels);
            t.Apply(false,true);
            return t;
        }

        void Box(Rect r,Color c,float corner = 14)
        {
            GUI.DrawTexture(r,Texture2D.whiteTexture,ScaleMode.StretchToFill,true,0,c,0,corner);
        }
        void Disc(Vector2 p,float radius,Color c,bool edge = false)
        {
            GUI.DrawTexture(new Rect(p.x-radius,p.y-radius,2*radius,2*radius),
                            edge ? ring : circle, ScaleMode.StretchToFill,true,0,c,0,0);
        }
        void Label(Rect r,string line,int size,Color c,bool left = false)
        {
            text.fontSize = size;
            text.normal.textColor = c;
            text.alignment = left ? TextAnchor.MiddleLeft : TextAnchor.MiddleCenter;
            GUI.Label(r,line,text);
        }
        void Key(Button key,Rect r,string caption,bool enabled=true,bool selected=false)
        {
            if (enabled) buttons[key] = r;
            bool bright = enabled && (selected || (buttonOwner>=0 && pressed==key));
            Box(r,bright ? Tones[1] : Slate);
            Label(r,caption,23,bright ? Ink : enabled ? White : Muted);
        }
        void Bar(Rect r,float ratio)
        {
            Box(r,Slate,5);
            r.width *= Mathf.Clamp01(ratio);
            if (r.width > 0) Box(r,Tones[1],5);
        }
        void OnGUI()
        {
            if (Event.current.type != EventType.Repaint) return;
            if (text == null)
            {
                text = new GUIStyle(GUI.skin.label) { fontStyle = FontStyle.Bold, clipping = TextClipping.Clip,
                    wordWrap = false, richText = false, padding = new RectOffset() };
                circle = Round(false);
                ring = Round(true);
            }
            Matrix4x4 original = GUI.matrix;
            GUI.matrix = Matrix4x4.TRS(new Vector3(offset.x,offset.y,0),Quaternion.identity,Vector3.one*scale);
            buttons.Clear();
            float cx = W/2;
            if (error.Length > 0) Notice(error);
            else if (overlayOpen) Notice("Close the floating panel to play");
            else if (local) SettingsPanel(cx);
            else if (confirm) ConfirmPanel(cx);
            else if (PlayingBack) Comparison(cx);
            else Live(cx);
            GUI.matrix = original;
        }

        void Notice(string message)
        {
            Box(new Rect(W/2-425,120,850,60),Ink);
            Label(new Rect(W/2-416,120,832,60),message,23,White);
        }
        string Applied()
        {
            int i = (int)state[17];
            return i == 0 ? "Raw  /  Assist off" : Names[i] + "  /  " + (int)state[18] + "%";
        }
        void SettingsPanel(float cx)
        {
            Box(new Rect(0,0,W,H),new Color(0,0,.04f,.46f),0);
            float x = cx-354;
            Box(new Rect(x-32,121,772,478),Ink,24);
            Label(new Rect(x,144,710,41),"IN-GAME CONTROLS     /     LOCAL ONLY",23,Tones[1],true);
            Label(new Rect(x,198,710,40),"Applied   " + Applied(),30,White,true);
            for(int i=0;i<3;i++)
                Key((Button)((int)Button.Raw+i),new Rect(x+i*240,259,227,73),Names[i],true,requested==i);
            string info = requested==2 && !Calibrated ? "Personalized needs a local calibration." :
                          strength==0 ? "Zero strength switches assist off." : "Only the movement stick is filtered.";
            Label(new Rect(x,345,707,43),info,23,Muted,true);
            Label(new Rect(x,405,210,64),"Strength  " + strength + "%",23,White,true);
            var track = new Rect(x+220,405,465,64);
            buttons[Button.Strength] = track;
            Bar(new Rect(track.x,433,track.width,9),strength*.01f);
            Disc(new Vector2(track.x+track.width*strength*.01f,437),19,Tones[1]);
            Key(Button.Close,new Rect(x,499,708,70),"Back to range",true,true);
        }
        void ConfirmPanel(float cx)
        {
            Box(new Rect(cx-415,158,830,404),Ink,23);
            Label(new Rect(cx-390,186,780,50),"Calibrate steering   /   30 seconds",32,White);
            Label(new Rect(cx-390,260,780,48),"Follow the gold marker with your left thumb.",24,Tones[0]);
            Label(new Rect(cx-390,312,780,42),"Complete six cues. Lift to pause. Your profile stays in this game.",22,Muted);
            Label(new Rect(cx-390,360,780,42),"Starting clears the current drive.",22,Muted);
            Key(Button.Cancel,new Rect(cx-369,443,262,72),"Cancel");
            Key(Button.Begin,new Rect(cx-91,443,460,72),"Start calibration",true,true);
        }
        void Live(float cx)
        {
            Box(new Rect(22,21,355,90),Ink);
            Label(new Rect(42,29,324,30),connected ? "RANGE LAB  /  CONNECTED" : "RANGE LAB  /  OFFLINE",19,
                  connected ? Tones[2] : Muted,true);
            Label(new Rect(42,57,324,47),Applied(),28,White,true);
            if (Calibrating)
            {
                Key(Button.Reset,new Rect(W-204,26,181,77),"Cancel");
                Box(new Rect(cx-340,136,680,153),Ink);
                Label(new Rect(cx-318,150,636,54),prompt,34,White);
                Label(new Rect(cx-318,208,636,36),"Follow the gold marker   /   " + (30*state[10]).ToString("0.0") +
                      " s   /   Lift to pause",22,Tones[0]);
                Bar(new Rect(cx-300,260,600,9),state[10]);
            }
            else
            {
                Key(Button.Map,new Rect(390,26,140,77),"Map",true,showMap);
                if (!connected) Key(Button.Controls,new Rect(W-707,26,239,77),"In-game controls");
                Key(Button.Calibrate,new Rect(W-457,26,164,77),"Calibrate");
                Key(Button.Reset,new Rect(W-282,26,119,77),"Reset");
                Key(Button.Replay,new Rect(W-152,26,130,77),"Replay",state[19]>0);
                if (state[27]>0) Notice("Drive complete   /   Replay or reset");
                else if (state[15]>=3) Notice(prompt);
                else if (state[8]==0) Notice("Move left   /   Look right   /   Pass the door, then turn right");
                if (showMap && HasMovement)
                {
                    Route(W-321,145,true);
                    Key(Button.Export,new Rect(W-535,145,190,74),"Save CSV");
                }
                else if (state[27]>0 && HasMovement)
                    Key(Button.Export,new Rect(cx-95,197,190,74),"Save CSV");
                Vector2 mid = new Vector2(cx,H/2);
                Color reticle = Clock < hitUntil ? Tones[2] : White;
                Disc(mid,4,reticle);
                for(int j=0;j<4;j++)
                {
                    float x = j==0 ? -18 : j==1 ? 18 : 0, y = j==2 ? -18 : j==3 ? 18 : 0;
                    int w = j<2 ? 15 : 3, h = j<2 ? 3 : 15;
                    Box(new Rect(mid.x+x-w*.5f,mid.y+y-h*.5f,w,h),reticle,1);
                }
                Disc(Trigger,88,state[6]>0 ? Tones[2] : new Color(0,.06f,.09f,.6f));
                Disc(Trigger,82,Tones[2],true);
                Disc(Trigger+Vector2.down*13,20,state[6]>0 ? Ink : Tones[2],true);
                Label(new Rect(Trigger.x-76,Trigger.y+12,152,36),"FIRE",22,state[6]>0 ? Ink : Tones[2]);
                Box(new Rect(cx-306,H-83,612,60),Ink);
                Label(new Rect(cx-306,H-83,612,60),state[8].ToString("0.0")+" s      /      Door hits  "+(int)state[9]+
                      "      /      Targets  "+hits,23,White);
            }
            Disc(stick,123,new Color(.02f,.05f,.08f,.61f));
            Disc(stick,Radius+9,Muted,true);
            if (Calibrating) Disc(stick+new Vector2(state[11],-state[12])*Radius,34,Tones[0],true);
            Vector2 knob = stick+new Vector2(state[4],-state[5])*Radius;
            Disc(knob,31,new Color(.2f,.75f,.82f,.7f));
            Disc(knob,31,White,true);
            Disc(knob,7,White);
        }
        void Route(float x,float y,bool live)
        {
            Box(new Rect(x,y,298,live ? 276 : 338),Ink);
            // Metre-space route and synchronized markers; the camera follows the played mode.
            float ox=x+63, oy=y+224;
            Box(new Rect(ox-36,oy-180,72,204),Slate,1);
            Box(new Rect(ox,oy-180,180,72),Slate,1);
            Box(new Rect(ox-36,oy-73,26,3),Muted,0);
            Box(new Rect(ox+10,oy-73,26,3),Muted,0);
            for (int i=0;i<LaneCount;i++)
                Disc(new Vector2(ox+12*state[21+2*i],oy-12*state[22+2*i]),11-3*i,Tones[i]);
            if (!live) return;
            Label(new Rect(x+13,y+2,272,38),"LIVE  /  FULL STRENGTH",19,Muted);
            for (int i=0;i<3;i++)
            {
                Disc(new Vector2(x+139,y+147+31*i),5,i<LaneCount ? Tones[i] : Muted);
                string name = i==0 ? "Raw" : i==1 ? "One Euro" : Calibrated ? "Model" : "Calibrate for model";
                Label(new Rect(x+153,y+130+31*i,142,34),name,18,i<LaneCount ? White : Muted,true);
            }
        }
        void Comparison(float cx)
        {
            int selected = (int)state[13];
            Box(new Rect(22,23,194,71),Ink);
            Label(new Rect(22,23,194,71),"REPLAY   /   POV",20,White);
            for (int i=0;i<3;i++)
                Key((Button)((int)Button.Camera0+i),new Rect(227+i*211,23,199,71),Names[i],
                    i!=2 || Calibrated,i==selected);
            Key(Button.Back,new Rect(W-212,23,190,71),"Exit replay");
            Key(Button.Export,new Rect(W-212,H-76,190,53),"Save CSV",HasMovement);
            Bar(new Rect(23,111,W-46,9),state[14]);
            if (state[20]==0)
            {
                Route(25,152,false);
                Label(new Rect(36,417,275,42),Names[selected]+"   /   "+state[8].ToString("0.0")+" s",21,Tones[selected]);
                Notice(Calibrated ? "Three modes   /   One recorded drive" : "Two modes   /   Calibrate for Personalized");
                return;
            }
            float x = cx-535;
            Box(new Rect(x,171,1070,457),Ink,24);
            Label(new Rect(x+25,195,1020,52),"One drive   /   Steering at full strength",32,White);
            string[] headings = { "Mode","Contacts","Cleared","Drift RMS","Turn delay","Matched" };
            float[] cols = { 23, 238, 389, 534, 707, 878 };
            float[] widths = { 212, 145, 141, 164, 168, 162 };
            for(int j=0;j<6;j++) Label(new Rect(x+cols[j],269,widths[j],34),headings[j],21,Muted);
            var rows = result.Split('\n');
            for(int i=0;i<3 && i+1<rows.Length;i++)
            {
                var fields = rows[i+1].Split(new[]{' '},StringSplitOptions.RemoveEmptyEntries);
                var y=314+i*60;
                Box(new Rect(x+18,y,1034,54),Slate,8);
                Label(new Rect(x+23,y,widths[0],54),Names[i],23,Tones[i]);
                if(fields.Length < 7) { Label(new Rect(x+238,y,725,54),"Complete calibration to compare",22,Muted); continue; }
                string[] data = { fields[1],fields[3],fields[4]=="--" ? "--" : fields[4]+" cm",
                                  fields[5]=="--" ? "--" : fields[5]+" ms",fields[6] };
                for(int j=1;j<6;j++) Label(new Rect(x+cols[j],y,widths[j],54),data[j-1],22,White);
            }
            Label(new Rect(x+18,507,1034,42),"Software turn delay relative to Raw   /   No touch-to-display measurement",22,Tones[1]);
            Label(new Rect(x+18,554,1034,42),"Lower is better for contacts and drift. A dash means insufficient data.",20,Muted);
        }
    }
}
