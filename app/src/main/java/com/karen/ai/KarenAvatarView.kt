package com.karen.ai

import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/** Downloads and renders the user-supplied OBJ/MTL avatar archive. */
class KarenAvatarView(context: Context) : LinearLayout(context) {
    private val status = TextView(context)
    private val viewer = WebView(context)
    private val modelDirectory = File(context.filesDir, "karen-avatar")
    private val archive = File(context.filesDir, "karen-avatar-model.zip")

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.rgb(8, 13, 28))
        status.text = "KAREN avatar: preparing 3D model..."
        status.textSize = 13f
        status.setTextColor(Color.rgb(0, 215, 255))
        status.setPadding(dp(4), dp(8), dp(4), dp(8))
        addView(status, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        viewer.setBackgroundColor(Color.rgb(8, 13, 28))
        viewer.settings.javaScriptEnabled = true
        viewer.settings.domStorageEnabled = true
        viewer.settings.allowFileAccess = true
        viewer.settings.allowContentAccess = true
        @Suppress("DEPRECATION")
        run {
            viewer.settings.allowFileAccessFromFileURLs = true
            viewer.settings.allowUniversalAccessFromFileURLs = true
        }
        viewer.webChromeClient = WebChromeClient()
        addView(viewer, LayoutParams(LayoutParams.MATCH_PARENT, dp(420)))
        prepareModel()
    }

    private fun prepareModel() {
        Thread {
            try {
                var obj = findModel()
                if (obj == null) {
                    downloadArchive()
                    extractArchive()
                    obj = findModel()
                }
                if (obj == null) throw IllegalStateException("FuturisticGirl.obj was not found in the ZIP.")
                val mtl = File(obj.parentFile, obj.nameWithoutExtension + ".mtl").takeIf { it.isFile }
                    ?: modelDirectory.walkTopDown().firstOrNull { it.isFile && it.extension.equals("mtl", true) }
                val model = obj
                post {
                    status.text = "KAREN 3D avatar ready. Drag to rotate; pinch to zoom."
                    viewer.loadDataWithBaseURL(
                        Uri.fromFile(model.parentFile).toString() + "/",
                        viewerHtml(model.name, mtl?.name),
                        "text/html", "UTF-8", null
                    )
                }
            } catch (error: Exception) {
                post { status.text = "3D avatar could not load: \${error.message ?: "unknown error"}" }
            }
        }.start()
    }

    private fun findModel(): File? {
        if (!modelDirectory.isDirectory) return null
        return modelDirectory.walkTopDown().firstOrNull { it.isFile && it.name.equals("FuturisticGirl.obj", true) }
            ?: modelDirectory.walkTopDown().firstOrNull { it.isFile && it.extension.equals("obj", true) }
    }

    private fun downloadArchive() {
        post { status.text = "Downloading KAREN 3D avatar (first launch only)..." }
        val url = URL("https://raw.githubusercontent.com/Uchihashan/Karen-ai-/Uchihashan-patch-1/.github/KAREN_AI_Blue_3D_Model.zip")
        val connection = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 20000
            readTimeout = 90000
            instanceFollowRedirects = true
            requestMethod = "GET"
        }
        try {
            if (connection.responseCode !in 200..299) throw IllegalStateException("Model download failed (HTTP \${connection.responseCode}).")
            connection.inputStream.use { input -> FileOutputStream(archive).use { output -> input.copyTo(output) } }
            if (archive.length() < 1024L) throw IllegalStateException("Downloaded model ZIP is incomplete.")
        } finally { connection.disconnect() }
    }

    private fun extractArchive() {
        modelDirectory.deleteRecursively()
        if (!modelDirectory.mkdirs() && !modelDirectory.isDirectory) throw IllegalStateException("Cannot create avatar storage folder.")
        val root = modelDirectory.canonicalFile
        var extractedBytes = 0L
        ZipInputStream(BufferedInputStream(FileInputStream(archive))).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val output = File(root, entry.name).canonicalFile
                if (output.path != root.path && !output.path.startsWith(root.path + File.separator)) {
                    throw IllegalStateException("Unsafe path inside avatar ZIP.")
                }
                if (entry.isDirectory) output.mkdirs() else {
                    output.parentFile?.mkdirs()
                    BufferedOutputStream(FileOutputStream(output)).use { stream ->
                        val buffer = ByteArray(32 * 1024)
                        while (true) {
                            val count = zip.read(buffer)
                            if (count < 0) break
                            extractedBytes += count
                            if (extractedBytes > 512L * 1024L * 1024L) throw IllegalStateException("Avatar archive exceeds 512 MB.")
                            stream.write(buffer, 0, count)
                        }
                    }
                }
                zip.closeEntry()
            }
        }
        if (findModel() == null) throw IllegalStateException("No OBJ model found after extraction.")
    }

    private fun viewerHtml(objName: String, mtlName: String?): String {
        val obj = JSONObject.quote(objName)
        val mtl = JSONObject.quote(mtlName ?: "")
        return """
<!doctype html><html><head>
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
<style>
html,body{margin:0;width:100%;height:100%;overflow:hidden;background:#080d1c}
canvas{display:block;width:100%;height:100%;touch-action:none}
#hint{position:absolute;bottom:10px;left:0;right:0;text-align:center;color:#8deaff;font:12px sans-serif;pointer-events:none}
#error{position:absolute;top:8px;left:8px;right:8px;color:#ffb4b4;font:12px sans-serif}
</style>
<script src="https://cdn.jsdelivr.net/npm/three@0.128.0/build/three.min.js"></script>
<script src="https://cdn.jsdelivr.net/npm/three@0.128.0/examples/js/loaders/MTLLoader.js"></script>
<script src="https://cdn.jsdelivr.net/npm/three@0.128.0/examples/js/loaders/OBJLoader.js"></script>
<script src="https://cdn.jsdelivr.net/npm/three@0.128.0/examples/js/controls/OrbitControls.js"></script>
</head><body><div id="error"></div><div id="hint">Drag to rotate · Pinch to zoom</div>
<script>
(function(){
 const base=location.href, objName=$obj, mtlName=$mtl;
 const scene=new THREE.Scene(); scene.background=new THREE.Color(0x080d1c);
 const camera=new THREE.PerspectiveCamera(35,innerWidth/innerHeight,0.01,1000);
 camera.position.set(0,1.2,4.5);
 const renderer=new THREE.WebGLRenderer({antialias:true,alpha:false});
 renderer.setPixelRatio(Math.min(devicePixelRatio||1,1.5)); renderer.setSize(innerWidth,innerHeight);
 renderer.outputEncoding=THREE.sRGBEncoding; document.body.appendChild(renderer.domElement);
 scene.add(new THREE.HemisphereLight(0xc9ecff,0x172039,1.35));
 const key=new THREE.DirectionalLight(0xffffff,2.1); key.position.set(3,5,4); scene.add(key);
 const rim=new THREE.DirectionalLight(0x26cfff,1.2); rim.position.set(-4,2,-3); scene.add(rim);
 const controls=new THREE.OrbitControls(camera,renderer.domElement);
 controls.enableDamping=true; controls.autoRotate=true; controls.autoRotateSpeed=1.1;
 function fail(e){document.getElementById('error').textContent='Model viewer: '+(e&&e.message?e.message:e);}
 function showObject(object){
   const box=new THREE.Box3().setFromObject(object), size=box.getSize(new THREE.Vector3()), center=box.getCenter(new THREE.Vector3());
   object.position.sub(center); const maxDim=Math.max(size.x,size.y,size.z)||1; object.scale.setScalar(2.7/maxDim);
   scene.add(object); controls.target.set(0,0,0); camera.position.set(0,0.6,4.8); controls.update();
 }
 function loadObj(materials){const loader=new THREE.OBJLoader(); if(materials)loader.setMaterials(materials); loader.load(base+encodeURIComponent(objName),showObject,undefined,fail);}
 if(mtlName){const loader=new THREE.MTLLoader(); loader.setPath(base); loader.load(mtlName,materials=>{materials.preload();loadObj(materials);},undefined,()=>loadObj(null));}
 else loadObj(null);
 addEventListener('resize',()=>{camera.aspect=innerWidth/innerHeight;camera.updateProjectionMatrix();renderer.setSize(innerWidth,innerHeight);});
 (function animate(){requestAnimationFrame(animate);controls.update();renderer.render(scene,camera);})();
})();
</script></body></html>
        """.trimIndent()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
