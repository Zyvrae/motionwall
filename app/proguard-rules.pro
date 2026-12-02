# Compose + framework handle themselves. Keep ONLY the WallpaperService
# entry point, which the system instantiates by name from the manifest.
-keep class com.motionwall.VideoWallpaperService { *; }
