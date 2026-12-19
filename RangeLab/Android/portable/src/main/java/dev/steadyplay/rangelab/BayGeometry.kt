package dev.steadyplay.rangelab

import kotlin.math.*

/**
 * Range Lab portable bay. Original modular geometry, materials and glyph layouts
 * by Team Arrakis. Released under CC0 1.0. No imported game or texture assets.
 * Coordinates match RangeLane: X right, Y up, Z forward, distances in metres.
 */
internal data class P3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: P3) = P3(x+o.x,y+o.y,z+o.z)
    operator fun minus(o: P3) = P3(x-o.x,y-o.y,z-o.z)
    operator fun times(s: Float) = P3(x*s,y*s,z*s)
    operator fun unaryMinus() = this * -1f
    fun cross(q: P3) = P3(y*q.z-z*q.y,z*q.x-x*q.z,x*q.y-y*q.x)
    fun dot(q: P3) = x*q.x+y*q.y+z*q.z
    fun unit() = this * (1f / sqrt(dot(this)).coerceAtLeast(.00001f))
}

private val X=P3(1f,0f,0f)
private val Y=P3(0f,1f,0f)
private val Z=P3(0f,0f,1f)
private const val COLD=0x61EDFF
private const val WARM=0xFFA84B
private const val WHITE=0xE8FAFF
private const val BODY=0xB4C6D0
private const val EDGE=0x627B8E
private const val INK=0x12212F
private const val SLATE=0x324757
private const val RUBBER=0x0A111B

/** Disc lies on a principal vertical plane. half size of the transparent billboard. */
internal data class Beacon(val p: P3,val side: Boolean,val size:Float=.60f)
internal val beacons = arrayOf(
    Beacon(P3(-1.925f,1.53f,5.56f),false),
    Beacon(P3(1.925f,1.80f,5.56f),false),
    Beacon(P3(.05f,1.62f,14.68f),false,.67f),
    Beacon(P3(14.68f,1.52f,10.28f),true),
    Beacon(P3(14.68f,1.80f,12.05f),true,.68f),
    Beacon(P3(14.68f,1.38f,13.72f),true)
)

/** Packed positions, normals, albedo, UV and a material selector. Built only on surface creation. */
internal class BayGeometry {
    private var data=FloatArray(4096)
    private var next=0
    fun vertices() = data.copyOf(next)
    private fun vertex(p:P3,n:P3,c:Int,u:Float,v:Float,m:Int) {
        if (next+12>data.size) data=data.copyOf(data.size*2)
        data[next++]=p.x; data[next++]=p.y; data[next++]=p.z
        data[next++]=n.x; data[next++]=n.y; data[next++]=n.z
        data[next++]=(c shr 16 and 255)/255f
        data[next++]=(c shr 8 and 255)/255f
        data[next++]=(c and 255)/255f
        data[next++]=u; data[next++]=v; data[next++]=m.toFloat()
    }

    private fun quad(a:P3,b:P3,c:P3,d:P3,n:P3,tint:Int,mat:Int=0,slot:Int=0) {
        val top=if(mat==2) (slot+.008f)/8f else 0f
        val bot=if(mat==2) (slot+.992f)/8f else 1f
        vertex(a,n,tint,0f,bot,mat);vertex(b,n,tint,1f,bot,mat);vertex(c,n,tint,1f,top,mat)
        vertex(c,n,tint,1f,top,mat);vertex(d,n,tint,0f,top,mat);vertex(a,n,tint,0f,bot,mat)
    }
    private fun plane(p:P3,u:P3,v:P3,n:P3,tint:Int,mat:Int=0,slot:Int=0) {
        val a=u*.5f; val b=v*.5f
        quad(p-a-b,p+a-b,p+a+b,p-a+b,n,tint,mat,slot)
    }
    private fun box(p:P3,w:Float,h:Float,d:Float,tint:Int,mat:Int=0) {
        val a=X*w; val b=Y*h; val c=Z*d
        for (sign in floatArrayOf(1f,-1f)) {
            plane(p+a*(sign*.5f),c,b,X*sign,tint,mat)
            plane(p+b*(sign*.5f),a,c,Y*sign,tint,mat)
            plane(p+c*(sign*.5f),a,b,Z*sign,tint,mat)
        }
    }

    private inner class Facade(val origin:P3,val inward:P3) {
        val u=P3(-inward.z,0f,inward.x)
        fun pos(x:Float,y:Float,z:Float) = origin+u*x+Y*y+inward*z
        fun tile(x:Float,y:Float,z:Float,w:Float,h:Float,tint:Int,mat:Int=0) =
            plane(pos(x,y,z),u*w,Y*h,inward,tint,mat)
        fun label(x:Float,y:Float,z:Float,w:Float,h:Float,i:Int,tint:Int=WHITE) =
            plane(pos(x,y,z),u*w,Y*h,inward,tint,2,i)
        fun part(x:Float,y:Float,z:Float,w:Float,h:Float,d:Float,c:Int,mat:Int=0) {
            if (inward.x==0f) box(pos(x,y,z),w,h,d,c,mat) else box(pos(x,y,z),d,h,w,c,mat)
        }
        fun segment(x:Float,w:Float,i:Int) {
            val side=if(i%2==0) 1f else -1f
            val split=side*w*.34f
            tile(x,2.09f,0f,w,4.22f,INK)
            part(x,1.96f,.016f,w-.075f,2.78f,.035f,if(i%3==1) 0xA5B7C1 else BODY)
            tile(x,1.93f,.038f,w-.19f,1.84f,0x94AAB7)
            tile(x,1.93f,.040f,w-.21f,1.825f,if(i%3==1) 0x96ADBA else 0xC7D6DD)
            tile(x+split,1.93f,.044f,.018f,1.86f,EDGE)
            tile(x+split+side*.045f,1.54f,.045f,.035f,.87f,WARM)
            for (s in floatArrayOf(1f,-1f)) {
                tile(x+s*(w*.5f-.17f),.795f,.042f,.065f,.065f,SLATE)
                tile(x+s*(w*.5f-.17f),3.09f,.042f,.065f,.065f,SLATE)
            }
            tile(x,.31f,.018f,w-.08f,.38f,SLATE)
            tile(x,.14f,.021f,w-.14f,.037f,COLD,1)
            tile(x,3.67f,.012f,w-.08f,.46f,SLATE)
            tile(x,3.56f,.019f,w*.60f,.034f,COLD,1)
            for (n in 0..4) tile(x+side*(w*.23f+n*.072f),.315f,.023f,.046f,.135f,INK)
            if(i%3==0) label(x,3.045f,.049f,1.24f,.20f,4,INK)
            part(x-w*.5f+.025f,2.1f,.033f,.062f,4.2f,.075f,SLATE)
            if(i%2==0) {
                part(x-w*.5f+.015f,2.1f,.05f,.11f,4.2f,.08f,INK)
                tile(x-w*.5f+.015f,2.15f,.092f,.03f,1.73f,COLD,1)
            }
        }
        fun door() {
            for (s in floatArrayOf(1f,-1f)) {
                part(1.93f*s,1.42f,.012f,2.12f,2.78f,.027f,SLATE)
                tile(1.93f*s,1.62f,.036f,1.5f,2.05f,INK)
                tile(1.93f*s,1.62f,.04f,1.475f,2.025f,0x1D3345)
                tile(1.93f*s,.37f,.038f,1.44f,.075f,WARM,1)
                tile(1.93f*s,2.46f,.041f,1.15f,.022f,COLD,1)
                part(1.015f*s,1.39f,.042f,.308f,2.78f,.085f,EDGE)
                tile(.941f*s,1.335f,.09f,.069f,2.65f,COLD,1)
                tile(1.087f*s,1.34f,.09f,.084f,2.6f,INK)
                for(j in 0..7) {
                    val y=.21f+j*.29f
                    quad(pos(1.042f*s,y,.092f),pos(1.132f*s,y+.043f,.092f),
                        pos(1.132f*s,y+.171f,.092f),pos(1.042f*s,y+.128f,.092f),inward,WARM)
                }
                part(2.80f*s,1.41f,.032f,.088f,2.54f,.04f,EDGE)
            }
            part(0f,3.32f,.038f,5.98f,1.27f,.087f,SLATE)
            tile(0f,3.18f,.088f,4.52f,.86f,INK)
            tile(0f,2.665f,.092f,1.85f,.060f,COLD,1)
            label(0f,3.19f,.095f,2.94f,.503f,0)
            for(s in floatArrayOf(-1f,1f)) for(i in 0..2) {
                val x=s*(1.66f+i*.16f)
                tile(x,3.18f,.097f,.077f,.35f,COLD,1)
            }
        }
    }
    private fun wall(o:P3,n:P3,length:Float,pieces:Int) {
        val wall=Facade(o,n);val step=length/pieces
        for(i in 0 until pieces) wall.segment(-length*.5f+(i+.5f)*step,step,i)
    }
    private fun arrow(p:P3,f:P3,n:P3,size:Float,color:Int) {
        val side=n.cross(f)
        for (sign in floatArrayOf(-1f,1f)) {
            val edge=side*(size*.55f*sign)
            quad(p,p+edge-f*(size*.45f),p+edge-f*(size*.61f),p-f*(size*.16f),n,color,1)
        }
    }
    fun world():FloatArray {
        // Floor seams, service rails and raised overhead panels in two perpendicular modules.
        for (run in 0..1) {
            val along=if(run==0) Z else X
            val side=if(run==0) X else -Z
            val origin=if(run==0) P3(0f,0f,-2f) else P3(3f,0f,12f)
            val count=if(run==0) 17 else 12
            for(j in 0 until count) {
                val p=origin+along*(j+.5f)
                plane(p,side*6f,along,Y,RUBBER)
                plane(p+Y*4.2f,side*6f,along,-Y,INK)
                for (i in -2..2) {
                    val center=p+side*(1.2f*i)
                    plane(center+Y*.002f,side*1.186f,along*.987f,Y,if(i==0) 0x495F6D else 0x3C515F)
                    plane(center+Y*4.18f,side*1.169f,along*.951f,-Y,if(i==0)SLATE else 0x233948)
                }
                for(s in floatArrayOf(-1f,1f)) {
                    plane(p+Y*.004f+side*(s*2.54f),side*.20f,along*.91f,Y,INK)
                    plane(p+Y*.005f+side*(s*2.51f),side*.023f,along*.78f,Y,EDGE)
                    if(run==0 && j>13) continue
                    val q=p+side*(s*.63f)
                    plane(q+Y*.008f,side*.095f,along,Y,INK)
                    plane(q+Y*.009f,side*.036f,along*.99f,Y,COLD,1)
                    plane(q+Y*.010f+side*(s*.126f),side*.11f,along*.042f,Y,BODY)
                }
                if (j%3==1) {
                    box(p+Y*4.038f,if(run==0)6f else .195f,.25f,if(run==0).195f else 6f,SLATE)
                    for (s in floatArrayOf(-1f,1f)){
                        val lamp=p+Y*3.899f+side*(s*1.46f)
                        plane(lamp,side*1.89f,along*.162f,-Y,WHITE,1)
                        plane(lamp+Y*.19f+along*.19f,side*.236f,along*2.48f,-Y,WHITE,1)
                    }
                }
            }
        }
        for (z in listOf(1.7f,2.38f,4.95f,7.59f,9f)) arrow(P3(0f,.018f,z),Z,Y,.70f,COLD)
        for(x in listOf(.31f,1.07f,1.83f,4.54f,6.8f,9.5f,12.27f))arrow(P3(x,.018f,12f),X,Y,.74f,WARM)
        for(s in floatArrayOf(-1f,1f))plane(P3(1.53f,.009f,12f+s*.63f),X*2.93f,Z*.038f,Y,WARM,1)
        wall(P3(-3f,0f,6.5f),X,17f,6)
        wall(P3(3f,0f,3.5f),-X,11f,4)
        wall(P3(0f,0f,-2f),Z,6f,2)
        wall(P3(6f,0f,15f),-Z,18f,6)
        wall(P3(9f,0f,9f),Z,12f,4)
        wall(P3(15f,0f,12f),-X,6f,2)
        for(s in floatArrayOf(-1f,1f)) {
            box(P3(1.93f*s,2.1f,6f),2.14f,4.2f,.4f,INK)
            Facade(P3(0f,0f,6f+.2f*s),Z*s).door()
            plane(P3(.858f*s,1.31f,6f),Z*.36f,Y*2.58f,X*(-s),SLATE)
        }
        box(P3(0f,3.4f,6f),1.72f,1.6f,.4f,INK)
        plane(P3(0f,.011f,6f),X*1.7f,Z*.063f,Y,WARM,1)
        val turn=Facade(P3(0f,0f,15f),-Z)
        turn.tile(0f,1.91f,.12f,5.96f,2.84f,INK)
        turn.label(0f,2.87f,.126f,2.84f,.45f,1)
        for(x in listOf(-2.41f,-1.86f,-1.31f,1.44f,1.99f,2.54f))
            arrow(P3(x,1.63f,14.84f),X,-Z,.82f,WARM)
        val end=Facade(P3(15f,0f,12f),-X)
        end.tile(0f,1.92f,.12f,5.98f,2.82f,INK)
        end.label(0f,2.888f,.13f,3.58f,.55f,2)
        val back=Facade(P3(0f,0f,-2f),Z)
        back.tile(0f,1.8f,.125f,5.90f,1.51f,INK)
        back.label(0f,1.92f,.13f,4.38f,.77f,3)
        for (t in beacons) {
            val u=if(t.side) -Z else X
            val n=if(t.side) -X else -Z
            plane(t.p+Y*(-t.size*.87f)-n*.018f,u*(t.size*.8f),Y*.070f,n,COLD,1)
            plane(t.p+Y*(-t.size*1.01f)-n*.015f,u*(t.size*.98f),Y*.083f,n,EDGE)
        }
        return vertices()
    }

    fun target():FloatArray {
        plane(P3(0f,0f,0f),X*2f,Y*2f,-Z,WHITE,3)
        return vertices()
    }

    // A chamfered, layered rail blaster in local weapon space. Far end converges on the crosshair.
    fun blaster():FloatArray {
        fun shell(z0:Float,z1:Float,y:Float,w:Float,h:Float,bevel:Float,col:Int) {
            val b=bevel.coerceAtMost(min(w,h)*.8f)
            val face=listOf(P3(-w+b,h+y,z0),P3(w-b,h+y,z0),P3(w,h-b+y,z0),
                P3(w,-h+b+y,z0),P3(w-b,-h+y,z0),P3(-w+b,-h+y,z0),
                P3(-w,-h+b+y,z0),P3(-w,h-b+y,z0))
            for (i in 0..7) {
                val a=face[i];val d=face[(i+1)%8];val shift=Z*(z1-z0)
                quad(a,d,d+shift,a+shift,(d-a).cross(Z).unit()*-1f,col)
                val center=P3(0f,y,z0)
                quad(center,a,d,center,-Z,col)
                quad(center+shift,a+shift,d+shift,center+shift,Z,col)
            }
        }
        shell(.09f,.52f,0f,.065f,.071f,.017f,INK)
        shell(.114f,.31f,.008f,.072f,.072f,.018f,0x536D7E)
        shell(.284f,.428f,.006f,.072f,.075f,.019f,BODY)
        shell(.436f,.55f,.004f,.067f,.070f,.019f,BODY)
        shell(.55f,.635f,.012f,.053f,.054f,.015f,RUBBER)
        shell(.626f,.67f,.014f,.049f,.049f,.013f,EDGE)
        shell(.675f,.715f,.014f,.046f,.046f,.011f,INK)
        shell(.661f,.672f,.014f,.05f,.05f,.012f,WARM)
        for(s in floatArrayOf(-1f,1f)){
            box(P3(s*.073f,.012f,.30f),.008f,.048f,.31f,INK)
            box(P3(s*.078f,.023f,.344f),.003f,.010f,.155f,COLD,1)
            box(P3(s*.038f,.10f,.363f),.010f,.068f,.027f,INK)
            box(P3(s*.038f,.119f,.348f),.006f,.014f,.003f,COLD,1)
            box(P3(s*.040f,.079f,.48f),.010f,.008f,.10f,WARM)
            for(i in 0..4) box(P3(s*.073f,.023f,.484f+i*.012f),.006f,.035f,.007f,INK)
        }
        box(P3(0f,.135f,.363f),.084f,.009f,.027f,INK)
        box(P3(0f,.082f,.41f),.059f,.014f,.295f,INK)
        for(j in 0..6)box(P3(0f,.094f,.445f+j*.017f),.060f,.009f,.009f,SLATE)
        box(P3(0f,.082f,.268f),.090f,.012f,.123f,RUBBER)
        box(P3(0f,.090f,.283f),.069f,.005f,.062f,SLATE)
        for(j in 0..3)box(P3(0f,.094f,.258f+j*.015f),.054f,.004f,.009f,COLD,1)
        box(P3(.001f,-.077f,.223f),.065f,.124f,.080f,RUBBER)
        box(P3(-.073f,-.070f,.434f),.078f,.068f,.133f,0x364452)
        for (j in 0..3)shell(.379f+j*.035f,.408f+j*.035f,-.071f,.083f,.042f,.018f,0x20303A)
        shell(.08f,.35f,-.112f,.096f,.050f,.026f,SLATE)
        return vertices()
    }
    fun flash():FloatArray {
        plane(P3(0f,.014f,.74f),X*.32f,Y*.32f,-Z,WHITE,4)
        return vertices()
    }
}

