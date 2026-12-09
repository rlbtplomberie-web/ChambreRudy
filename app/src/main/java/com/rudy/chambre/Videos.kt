package com.rudy.chambre

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.webkit.WebResourceResponse
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.webkit.WebViewAssetLoader
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/*
 * Les videos de Shinato et des pages (dossiers shinato/ et web/).
 *
 * Un APK ne peut pas depasser 4,29 Go (c'est un fichier zip). Avec ses
 * centaines de videos, le jeu arrivait au bout. Ces videos ne sont donc plus
 * rangees dans l'APK : au premier lancement, le jeu les telecharge une seule
 * fois depuis le depot GitHub et les range dans son propre espace prive
 * (filesDir/videos). La galerie du telephone ne voit pas cet espace.
 *
 * Ensuite, chaque page qui demande une video la recoit depuis ce dossier,
 * exactement comme avant depuis l'APK : rien ne change pour les jeux.
 *
 * La liste des videos (chemin + taille) est fabriquee pendant la compilation
 * (videos.txt, a la racine des assets). A chaque lancement, on verifie que
 * toutes sont la ; s'il en manque (nouvelle mise a jour), on telecharge
 * seulement celles qui manquent.
 */
object Videos {

    private const val DEPOT =
        "https://raw.githubusercontent.com/rlbtplomberie-web/ChambreRudy/main/app/src/main/assets/"

    class Video(val chemin: String, val taille: Long)

    fun dossier(ctx: Context): File = File(ctx.filesDir, "videos")

    /** La liste des videos attendues, telle que la compilation l'a ecrite. */
    fun liste(ctx: Context): List<Video> = try {
        ctx.assets.open("videos.txt").bufferedReader().useLines { lignes ->
            lignes.mapNotNull { l ->
                val p = l.split('\t')
                if (p.size == 2 && p[0].isNotBlank()) Video(p[0], p[1].trim().toLongOrNull() ?: -1L) else null
            }.toList()
        }
    } catch (_: Throwable) { emptyList() }

    private fun complete(ctx: Context, v: Video): Boolean {
        val f = File(dossier(ctx), v.chemin)
        return f.isFile && (v.taille < 0 || f.length() == v.taille)
    }

    fun manquantes(ctx: Context): List<Video> = liste(ctx).filter { !complete(ctx, it) }

    /**
     * Ce qui sert les fichiers aux pages (« /assets/... ») : une video
     * telechargee est lue depuis le dossier du jeu, tout le reste depuis
     * l'APK, comme avant.
     */
    fun servir(ctx: Context): WebViewAssetLoader.PathHandler {
        val apk = WebViewAssetLoader.AssetsPathHandler(ctx)
        val racine = dossier(ctx)
        return WebViewAssetLoader.PathHandler { chemin ->
            val bas = chemin.lowercase()
            if (bas.endsWith(".mp4") || bas.endsWith(".webm")) {
                val f = File(racine, chemin.trimStart('/'))
                if (f.isFile && f.canonicalPath.startsWith(racine.canonicalPath)) {
                    try {
                        val type = if (bas.endsWith(".webm")) "video/webm" else "video/mp4"
                        return@PathHandler WebResourceResponse(type, null, FileInputStream(f))
                    } catch (_: Throwable) {}
                }
            }
            apk.handle(chemin)
        }
    }

    // ===================== le telechargement =====================

    private fun enWifi(ctx: Context): Boolean = try {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        caps != null && (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
    } catch (_: Throwable) { true }

    private fun mo(octets: Long): String =
        if (octets >= 1_000_000_000L) String.format(java.util.Locale.FRANCE, "%.2f Go", octets / 1e9)
        else String.format(java.util.Locale.FRANCE, "%.0f Mo", octets / 1e6)

    /** Une video : reprend la ou elle s'etait arretee si un morceau existe deja. */
    private fun telechargerUne(ctx: Context, v: Video, recu: AtomicLong) {
        val fin = File(dossier(ctx), v.chemin)
        fin.parentFile?.mkdirs()
        val morceau = File(fin.path + ".part")
        var essai = 0
        while (true) {
            essai++
            var connexion: HttpURLConnection? = null
            try {
                val deja = if (morceau.isFile) morceau.length() else 0L
                connexion = (URL(DEPOT + v.chemin).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20000
                    readTimeout = 60000
                    if (deja > 0) setRequestProperty("Range", "bytes=$deja-")
                }
                val code = connexion.responseCode
                val ajout = code == 206 && deja > 0
                if (code != 200 && code != 206) throw java.io.IOException("réponse $code")
                if (!ajout && deja > 0) recu.addAndGet(-deja)        // on repart de zero
                connexion.inputStream.use { entree ->
                    FileOutputStream(morceau, ajout).use { sortie ->
                        val tampon = ByteArray(64 * 1024)
                        while (true) {
                            val n = entree.read(tampon)
                            if (n < 0) break
                            sortie.write(tampon, 0, n)
                            recu.addAndGet(n.toLong())
                        }
                    }
                }
                if (v.taille >= 0 && morceau.length() != v.taille) {
                    recu.addAndGet(-morceau.length()); morceau.delete()
                    throw java.io.IOException("taille incorrecte")
                }
                if (fin.exists()) fin.delete()
                if (!morceau.renameTo(fin)) throw java.io.IOException("rangement impossible")
                return
            } catch (e: Throwable) {
                if (essai >= 6) throw e
                Thread.sleep(2000L * essai)
            } finally {
                try { connexion?.disconnect() } catch (_: Throwable) {}
            }
        }
    }

    /**
     * L'ecran de telechargement, par-dessus tout. Quand toutes les videos
     * sont la (ou si on choisit de jouer quand meme), on appelle [ensuite].
     */
    fun ecranTelechargement(act: Activity, ensuite: () -> Unit) {
        val racine = FrameLayout(act).apply { setBackgroundColor(0xFF0E0B14.toInt()) }
        val boite = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(60, 40, 60, 40)
        }
        val titre = TextView(act).apply {
            setTextColor(0xFFFFEEC2.toInt()); textSize = 20f; gravity = Gravity.CENTER
            text = "Les vidéos du jeu"
        }
        val info = TextView(act).apply {
            setTextColor(0xFFE8DDF5.toInt()); textSize = 14f; gravity = Gravity.CENTER
            setPadding(0, 24, 0, 24)
        }
        val barre = ProgressBar(act, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000; progress = 0
        }
        val etat = TextView(act).apply {
            setTextColor(0xFFBFB3D1.toInt()); textSize = 13f; gravity = Gravity.CENTER
            setPadding(0, 16, 0, 16)
        }
        val bouton1 = Button(act)
        val bouton2 = Button(act)
        boite.addView(titre)
        boite.addView(info)
        boite.addView(barre, LinearLayout.LayoutParams(-1, -2))
        boite.addView(etat)
        boite.addView(bouton1, LinearLayout.LayoutParams(-2, -2))
        boite.addView(bouton2, LinearLayout.LayoutParams(-2, -2))
        racine.addView(boite, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        act.setContentView(racine)
        act.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        var fini = false
        fun terminer() {
            if (fini) return
            fini = true
            act.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            ensuite()
        }

        fun lancer() {
            val aFaire = manquantes(act)
            if (aFaire.isEmpty()) { terminer(); return }
            val total = aFaire.sumOf { maxOf(0L, it.taille) }
            val libre = act.filesDir.usableSpace
            if (libre < total + 200_000_000L) {
                info.text = "Il faut ${mo(total)} de libre sur le téléphone pour les vidéos.\n" +
                        "Il reste seulement ${mo(libre)}. Libère un peu de place puis réessaie."
                bouton1.text = "Réessayer"; bouton1.visibility = View.VISIBLE
                bouton1.setOnClickListener { lancer() }
                bouton2.text = "Jouer sans les vidéos"; bouton2.visibility = View.VISIBLE
                bouton2.setOnClickListener { terminer() }
                return
            }
            info.text = "Le jeu récupère ses vidéos, une seule fois (${mo(total)}).\n" +
                    "Elles restent rangées dans le jeu : elles n'apparaissent pas dans ta galerie.\n" +
                    "Laisse le jeu ouvert jusqu'à la fin."
            bouton1.visibility = View.GONE; bouton2.visibility = View.GONE
            val recu = AtomicLong(0)
            // les morceaux deja recus d'un essai precedent comptent deja
            for (v in aFaire) {
                val p = File(File(dossier(act), v.chemin).path + ".part")
                if (p.isFile) recu.addAndGet(p.length())
            }
            val faites = AtomicInteger(0)
            val ratees = AtomicInteger(0)
            val pool = Executors.newFixedThreadPool(3)
            for (v in aFaire) pool.execute {
                try { telechargerUne(act, v, recu) } catch (_: Throwable) { ratees.incrementAndGet() }
                faites.incrementAndGet()
            }
            pool.shutdown()
            Thread {
                while (!pool.awaitTermination(400, TimeUnit.MILLISECONDS)) {
                    val r = recu.get(); val n = faites.get()
                    act.runOnUiThread {
                        barre.progress = if (total > 0) ((r * 1000) / total).toInt().coerceIn(0, 1000) else 0
                        etat.text = "${mo(r)} / ${mo(total)}   —   ${n} / ${aFaire.size} vidéos"
                    }
                }
                act.runOnUiThread {
                    if (ratees.get() == 0) { barre.progress = 1000; terminer() }
                    else {
                        info.text = "${ratees.get()} vidéo(s) n'ont pas pu être récupérées.\n" +
                                "Vérifie ta connexion puis réessaie : seules celles-là seront téléchargées."
                        bouton1.text = "Réessayer"; bouton1.visibility = View.VISIBLE
                        bouton1.setOnClickListener { lancer() }
                        bouton2.text = "Jouer quand même"; bouton2.visibility = View.VISIBLE
                        bouton2.setOnClickListener { terminer() }
                    }
                }
            }.start()
        }

        if (enWifi(act)) lancer()
        else {
            val total = manquantes(act).sumOf { maxOf(0L, it.taille) }
            info.text = "Le jeu doit récupérer ses vidéos une seule fois (${mo(total)}).\n" +
                    "Tu n'es pas en Wi-Fi : connecte-toi au Wi-Fi puis appuie sur « Réessayer »."
            bouton1.text = "Réessayer"; bouton1.visibility = View.VISIBLE
            bouton1.setOnClickListener {
                if (enWifi(act)) lancer()
                else info.text = "Toujours pas de Wi-Fi.\nTu peux aussi télécharger avec tes données mobiles (${mo(total)})."
            }
            bouton2.text = "Télécharger quand même"; bouton2.visibility = View.VISIBLE
            bouton2.setOnClickListener { lancer() }
        }
        etat.setTextColor(Color.rgb(191, 179, 209))
    }
}
