package dev.steadyplay.rangelab

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.opengl.GLES30 as GL
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.SystemClock
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.*

/**
 * Native rendering fallback for the same SDK-enabled range. The host owns all pointers
 * and simulation. This view receives poses and explicit shots only.
 */
class BayView(context:Context) : GLSurfaceView(context), GLSurfaceView.Renderer {
    private val state = Any()
    private val player = FloatArray(5)
    private val frame = FloatArray(5)
    private val lastHits = LongArray(beacons.size)
    private val age = FloatArray(beacons.size)
    private var lastShot = 0L
    private var phase = 0f
    private var lastFrame = 0L
    private var aspect = 2f
    private var program = 0
    private var mvpLoc = -1
    private var typeLoc = -1
    private var timeLoc = -1
    private var ageLoc = -1
    private var cameraLoc = -1
    private val projection = FloatArray(16)
    private val view = FloatArray(16)
    private val vp = FloatArray(16)
    private val model = FloatArray(16)
    private val mvp = FloatArray(16)
    private val vaos = IntArray(4)
    private val buffers = IntArray(4)
    private val counts = IntArray(4)

    init {
        setEGLContextClientVersion(3)
        // RGB888 and a 24-bit depth buffer keep adjacent metal details from flickering.
        setEGLConfigChooser(8,8,8,0,24,0)
        preserveEGLContextOnPause = true
        setRenderer(this)
        renderMode = RENDERMODE_CONTINUOUSLY
    }

    fun pose(x:Float,z:Float,yawDeg:Float,pitchDeg:Float,speed:Float) {
        synchronized(state) {
            player[0]=x; player[1]=z
            player[2]=yawDeg; player[3]=pitchDeg; player[4]=speed.coerceIn(0f,1f)
        }
    }

    fun resetTargets() {
        synchronized(state) { lastHits.fill(0L); lastShot=0L }
    }

    /** Segment vs a solid box in the horizontal plane. Both jamb boxes are full depth. */
    private fun intersects(x:Float,z:Float,dx:Float,dz:Float,l:Float,r:Float,b:Float,t:Float):Boolean {
        var near=0f;var far=1f
        if(abs(dx)<.000001f) {
            if (x<l || x>r) return false
        } else {
            val a=(l-x)/dx;val c=(r-x)/dx
            near=max(near,min(a,c));far=min(far,max(a,c))
        }
        if(abs(dz)<.000001f) {
            if(z<b || z>t) return false
        } else {
            val a=(b-z)/dz;val c=(t-z)/dz
            near=max(near,min(a,c));far=min(far,max(a,c))
        }
        return near<=far
    }

    /** Only the ray through the reticle can score. Rendering never adjusts view direction. */
    fun fire():Boolean = synchronized(state) {
        val now=SystemClock.elapsedRealtimeNanos()
        lastShot=now
        val x=player[0];val z=player[1]
        val yaw=player[2]*(PI/180).toFloat()
        val pitch=player[3]*(PI/180).toFloat()
        val dx=sin(yaw)*cos(pitch);val dy=-sin(pitch);val dz=cos(yaw)*cos(pitch)
        var winner=-1;var closest=50f
        for(i in beacons.indices) {
            if(lastHits[i]!=0L && now-lastHits[i]<800_000_000L) continue
            val o=beacons[i]
            val normalSpeed=if(o.side)dx else dz
            if(normalSpeed<=.0001f) continue
            val distance=(if(o.side) o.p.x-x else o.p.z-z)/normalSpeed
            if(distance<=.04f || distance>=closest) continue
            val sx=dx*distance;val sz=dz*distance
            val u=if(o.side) z+sz-o.p.z else x+sx-o.p.x
            val v=EYE+dy*distance-o.p.y
            val radius=o.size*RADIUS
            if (u*u+v*v>radius*radius) continue
            // The arm of the L and its blind corner plus the two doorway cheeks.
            if (intersects(x,z,sx,sz,3f,15f,-2f,9f) ||
                intersects(x,z,sx,sz,-3f,-.86f,5.8f,6.2f) ||
                intersects(x,z,sx,sz,.86f,3f,5.8f,6.2f)) continue
            closest=distance;winner=i
        }
        if(winner>=0) lastHits[winner]=now
        winner>=0
    }

    private fun shader(type:Int,source:String):Int {
        val id=GL.glCreateShader(type)
        GL.glShaderSource(id,source);GL.glCompileShader(id)
        val ok=IntArray(1);GL.glGetShaderiv(id,GL.GL_COMPILE_STATUS,ok,0)
        check(ok[0]==GL.GL_TRUE) {GL.glGetShaderInfoLog(id)}
        return id
    }

    override fun onSurfaceCreated(unused:GL10?,config:EGLConfig?) {
        val vs=shader(GL.GL_VERTEX_SHADER,VERTEX)
        val fs=shader(GL.GL_FRAGMENT_SHADER,FRAGMENT)
        program=GL.glCreateProgram()
        GL.glAttachShader(program,vs);GL.glAttachShader(program,fs)
        GL.glLinkProgram(program)
        val ok=IntArray(1);GL.glGetProgramiv(program,GL.GL_LINK_STATUS,ok,0)
        check(ok[0]==GL.GL_TRUE){GL.glGetProgramInfoLog(program)}
        GL.glDeleteShader(vs);GL.glDeleteShader(fs);GL.glUseProgram(program)
        mvpLoc=GL.glGetUniformLocation(program,"uMvp")
        typeLoc=GL.glGetUniformLocation(program,"uType")
        timeLoc=GL.glGetUniformLocation(program,"uTime")
        ageLoc=GL.glGetUniformLocation(program,"uAge")
        cameraLoc=GL.glGetUniformLocation(program,"uEye")
        GL.glGenVertexArrays(4,vaos,0);GL.glGenBuffers(4,buffers,0)
        upload(0,BayGeometry().world())
        upload(1,BayGeometry().blaster())
        upload(2,BayGeometry().target())
        upload(3,BayGeometry().flash())
        decals()
        GL.glDisable(GL.GL_CULL_FACE)
        GL.glEnable(GL.GL_DEPTH_TEST);GL.glDepthFunc(GL.GL_LEQUAL)
        GL.glClearColor(.068f,.126f,.165f,1f)
        GL.glBlendFunc(GL.GL_SRC_ALPHA,GL.GL_ONE_MINUS_SRC_ALPHA)
        lastFrame=0L
    }

    private fun upload(index:Int,vertices:FloatArray) {
        val buffer=ByteBuffer.allocateDirect(vertices.size*4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        buffer.put(vertices);buffer.position(0)
        counts[index]=vertices.size/12
        GL.glBindVertexArray(vaos[index])
        GL.glBindBuffer(GL.GL_ARRAY_BUFFER,buffers[index])
        GL.glBufferData(GL.GL_ARRAY_BUFFER,vertices.size*4,buffer,GL.GL_STATIC_DRAW)
        for(k in 0..3) {
            GL.glEnableVertexAttribArray(k)
            GL.glVertexAttribPointer(k,3,GL.GL_FLOAT,false,48,k*12)
        }
        GL.glBindVertexArray(0)
    }
    private fun decals() {
        val bitmap=Bitmap.createBitmap(1024,1024,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(bitmap)
        val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color=Color.WHITE;typeface=Typeface.create("sans-serif-black",Typeface.NORMAL)
            textSize=103f;textAlign=Paint.Align.CENTER;letterSpacing=.06f
        }
        val text=listOf("01   /   ENTRY","02   /   TURN","03   /   FIRING BAY","RANGE   LAB","STEADYPLAY")
        for((index,label) in text.withIndex()) {
            paint.textScaleX=1f
            paint.textScaleX=(963f/paint.measureText(label)).coerceIn(.56f,1.33f)
            canvas.drawText(label,512f,128f*index+64f-(paint.ascent()+paint.descent())*.5f,paint)
        }
        val tex=IntArray(1)
        GL.glGenTextures(1,tex,0)
        GL.glActiveTexture(GL.GL_TEXTURE0)
        GL.glBindTexture(GL.GL_TEXTURE_2D,tex[0])
        GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_MIN_FILTER,GL.GL_LINEAR_MIPMAP_LINEAR)
        GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_MAG_FILTER,GL.GL_LINEAR)
        GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_WRAP_S,GL.GL_CLAMP_TO_EDGE)
        GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_WRAP_T,GL.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GL.GL_TEXTURE_2D,0,bitmap,0)
        GL.glGenerateMipmap(GL.GL_TEXTURE_2D)
        GL.glUniform1i(GL.glGetUniformLocation(program,"uAtlas"),0)
        bitmap.recycle()
    }
    override fun onSurfaceChanged(unused:GL10?,width:Int,height:Int) {
        GL.glViewport(0,0,width,height)
        aspect=width.toFloat()/max(1,height)
        Matrix.perspectiveM(projection,0,68f,aspect,.04f,48f)
    }
    private fun draw(which:Int,matrix:FloatArray) {
        GL.glUniformMatrix4fv(mvpLoc,1,false,matrix,0)
        GL.glUniform1i(typeLoc,which)
        GL.glBindVertexArray(vaos[which])
        GL.glDrawArrays(GL.GL_TRIANGLES,0,counts[which])
    }
    override fun onDrawFrame(unused:GL10?) {
        val now=SystemClock.elapsedRealtimeNanos()
        val shotAge=synchronized(state) {
            player.copyInto(frame)
            for(i in lastHits.indices)age[i]=if(lastHits[i]==0L)10f else (now-lastHits[i])*1e-9f
            if(lastShot==0L)10f else (now-lastShot)*1e-9f
        }
        val dt=((now-lastFrame)*1e-9f).coerceIn(0f,.04f)
        lastFrame=now
        val yaw=frame[2]*(PI/180).toFloat();val pitch=frame[3]*(PI/180).toFloat()
        val x=frame[0];val z=frame[1]
        val cr=cos(yaw);val sr=sin(yaw);val cp=cos(pitch);val sp=sin(pitch)
        // Camera right, up and negative forward in the +Z-forward world.
        Matrix.setIdentityM(view,0)
        view[0]=cr;view[8]=-sr
        view[1]=sr*sp;view[5]=cp;view[9]=cr*sp
        view[2]=-sr*cp;view[6]=sp;view[10]=-cr*cp
        Matrix.translateM(view,0,-x,-EYE,-z)
        Matrix.multiplyMM(vp,0,projection,0,view,0)
        GL.glClear(GL.GL_COLOR_BUFFER_BIT or GL.GL_DEPTH_BUFFER_BIT)
        GL.glUseProgram(program)
        GL.glUniform1f(timeLoc,(now%120_000_000_000L)*1e-9f)
        GL.glUniform3f(cameraLoc,x,EYE,z)
        draw(0,vp)
        GL.glEnable(GL.GL_BLEND)
        GL.glDepthMask(false)
        for(i in beacons.indices) {
            val o=beacons[i]
            Matrix.setIdentityM(model,0)
            Matrix.translateM(model,0,o.p.x,o.p.y,o.p.z)
            if(o.side)Matrix.rotateM(model,0,90f,0f,1f,0f)
            Matrix.scaleM(model,0,o.size,o.size,1f)
            Matrix.multiplyMM(mvp,0,vp,0,model,0)
            GL.glUniform1f(ageLoc,age[i])
            draw(2,mvp)
        }
        GL.glDepthMask(true)
        GL.glDisable(GL.GL_BLEND)
        // Weapon has its own near layer. It never modifies aim or view transform.
        GL.glClear(GL.GL_DEPTH_BUFFER_BIT)
        val recoil=exp(-max(shotAge,0f)*17f)
        phase=(phase+dt*(1.35f+frame[4]*7f))%6.2831855f
        Matrix.setIdentityM(model,0)
        Matrix.scaleM(model,0,1f,1f,-1f)
        Matrix.translateM(model,0,.235f*(aspect/1.85f).coerceIn(.74f,1.25f)+sin(phase)*.006f*frame[4],
            -.218f+cos(phase*2f)*(.0012f+.005f*frame[4]),-.046f*recoil)
        Matrix.rotateM(model,0,-8f,0f,1f,0f)
        Matrix.rotateM(model,0,-5f-recoil*4.4f,1f,0f,0f)
        Matrix.multiplyMM(mvp,0,projection,0,model,0)
        draw(1,mvp)
        if(shotAge<.09f) {
            GL.glEnable(GL.GL_BLEND)
            GL.glUniform1f(ageLoc,max(0f,shotAge))
            draw(3,mvp)
            GL.glDisable(GL.GL_BLEND)
        }
        GL.glBindVertexArray(0)
    }
    companion object {
        private const val EYE=1.62f
        private const val RADIUS=.75f
        private const val VERTEX="""#version 300 es
layout(location=0) in vec3 aPos;
layout(location=1) in vec3 aNormal;
layout(location=2) in vec3 aTint;
layout(location=3) in vec3 aTex;
uniform mat4 uMvp;
out highp vec3 p;
out mediump vec3 normal;
out mediump vec3 tint;
out highp vec2 uv;
flat out mediump int material;
void main(){
 p=aPos; normal=aNormal; tint=aTint; uv=aTex.xy; material=int(aTex.z+0.5);
 gl_Position=uMvp*vec4(aPos,1.0);
}"""
        private const val FRAGMENT="""#version 300 es
precision highp float;
in highp vec3 p;
in mediump vec3 normal;
in mediump vec3 tint;
in highp vec2 uv;
flat in mediump int material;
uniform vec3 uEye;
uniform sampler2D uAtlas;
uniform int uType;
uniform float uTime;
uniform float uAge;
out vec4 frag;
float stripe(float v,float r,float w){
 float aa=max(fwidth(v),0.0003);
 return 1.0-smoothstep(w-aa,w+aa,abs(v-r));
}
void main(){
 if(material==2){
  float a=texture(uAtlas,uv).a;
  if(a<0.45) discard;
  frag=vec4(tint,1.0);return;
 }
 if(material==3 || material==4){
  vec2 d=2.0*uv-1.0;float r=length(d);
  if(material==4){
    float burst=clamp((1.0-r)*1.7,0.0,1.0)*(1.0-0.72*uAge/.09);
    float spokes=pow(abs(cos(atan(d.y,d.x)*6.0)),6.0);
    frag=vec4(1.0,.68+.32*burst,.27+.6*burst,burst*max(spokes,burst));return;
  }
  if(uAge<.8){
   float v=uAge/.8;
   float impact=stripe(r,.25+.75*v,.048);
   frag=vec4(.6,1.0,.65,(1.0-v)*(impact+max(0.0,1.0-r-v*4.0)));
   return;
  }
  float core=1.0-smoothstep(.135,.153,r);
  float rings=stripe(r,.75,.028)+stripe(r,.46,.018)+stripe(r,.245,.011);
  float dash=stripe(r,.86,.006)*smoothstep(.12,.28,cos(atan(d.y,d.x)*20.+uTime));
  float halo=exp(-abs(r-.75)*12.0);
  float disc=(1.0-smoothstep(.73,.75,r))*(.40+.07*cos(108.*d.y+uTime*7.0));
  float a=clamp(disc+halo*.39+core+rings+dash,0.0,1.0);
  vec3 col=mix(vec3(1.,.095,.34),vec3(1.,.95,.79),clamp(core+.56*rings+dash,0.0,1.0));
  frag=vec4(col,a);return;
 }
 if(material==1){frag=vec4(tint,1.0);return;}
 vec3 key=normalize(vec3(-.45,.88,-.35));
 float sun=max(dot(normal,key),0.0);
 float light=.66+.37*sun+.095*normal.y;
 vec2 e=min(uv,1.-uv)/max(fwidth(uv),vec2(.00001));
 float rim=1.0-smoothstep(.2,1.2,min(e.x,e.y));
 if(uType==1){
  float gloss=pow(max(dot(normalize(vec3(.14,.3,-.6)-p),normal),0.),8.);
  frag=vec4(tint*(light+.07)+vec3(.07,.095,.11)*(rim+gloss),1.);
  return;
 }
 float branch=step(3.,p.x);
 float along=mix(p.z,p.x,branch);
 float lateral=abs(mix(p.x,p.z-12.,branch));
 float wall=clamp(3.-lateral,0.,1.);
 float pools=.5+.5*cos((along+1.)*2.0944);
 float dist=length(uEye-p);
 light*=.93+.14*pools;
 vec3 col=tint*light;
 if(normal.y>.9){
  float rails=exp(-12.0*abs(lateral-.63));
  float threshold=exp(-4.0*abs(p.z-6.))*step(lateral,1.25);
  col*=.59+.41*smoothstep(0.,.6,wall);
  col+=vec3(.03,.18,.21)*rails+vec3(.18,.074,.012)*threshold;
  col+=vec3(.075,.1,.11)*pools*exp(-4.0*abs(lateral-1.47));
 }else{
  col*=.72+.28*smoothstep(.0,1.25,p.y);
  col+=vec3(.0,.12,.16)*(exp(-abs(p.y-.14)*7.)+exp(-abs(p.y-3.56)*4.));
 }
 float grain=fract(52.982*fract(dot(gl_FragCoord.xy,vec2(.06711,.00583))));
 col+=rim*vec3(.045,.054,.06)+.009*(grain-.5);
 col=mix(col,vec3(.38,.56,.65),clamp(dist*.012-.027,0.,.32));
 frag=vec4(col,1.);
}"""
    }
}

