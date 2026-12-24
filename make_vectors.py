import re, os
# Tabler Icons (MIT) outline paths -> Android vector drawables
icons = {
 "ic_flash": ["M13 3l0 7l6 0l-8 11l0 -7l-6 0l8 -11"],
 "ic_flash_off": ["M3 3l18 18",
   "M15.212 15.21l-4.212 5.79v-7h-6l3.79 -5.21m1.685 -2.32l2.525 -3.47v6m1 1h5l-2.104 2.893"],
 "ic_flip": ["M5 7h1a2 2 0 0 0 2 -2a1 1 0 0 1 1 -1h6a1 1 0 0 1 1 1a2 2 0 0 0 2 2h1a2 2 0 0 1 2 2v9a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-9a2 2 0 0 1 2 -2",
   "M11.245 15.904a3 3 0 0 0 3.755 -2.904m-2.25 -2.905a3 3 0 0 0 -3.75 2.905",
   "M14 13h2v2", "M10 13h-2v-2"],
 "ic_settings": ["M10.325 4.317c.426 -1.756 2.924 -1.756 3.35 0a1.724 1.724 0 0 0 2.573 1.066c1.543 -.94 3.31 .826 2.37 2.37a1.724 1.724 0 0 0 1.065 2.572c1.756 .426 1.756 2.924 0 3.35a1.724 1.724 0 0 0 -1.066 2.573c.94 1.543 -.826 3.31 -2.37 2.37a1.724 1.724 0 0 0 -2.572 1.065c-.426 1.756 -2.924 1.756 -3.35 0a1.724 1.724 0 0 0 -2.573 -1.066c-1.543 .94 -3.31 -.826 -2.37 -2.37a1.724 1.724 0 0 0 -1.065 -2.572c-1.756 -.426 -1.756 -2.924 0 -3.35a1.724 1.724 0 0 0 1.066 -2.573c-.94 -1.543 .826 -3.31 2.37 -2.37c1 .608 2.296 .07 2.572 -1.065",
   "M9 12a3 3 0 1 0 6 0a3 3 0 0 0 -6 0"],
 "ic_photo": ["M15 8h.01",
   "M3 6a3 3 0 0 1 3 -3h12a3 3 0 0 1 3 3v12a3 3 0 0 1 -3 3h-12a3 3 0 0 1 -3 -3v-12",
   "M3 16l5 -5c.928 -.893 2.072 -.893 3 0l5 5",
   "M14 14l1 -1c.928 -.893 2.072 -.893 3 0l3 3"],
}
os.makedirs("res/drawable", exist_ok=True)
for name, paths in icons.items():
    body = "\n".join(
        f'    <path android:pathData="{p}" android:strokeColor="#FFFFFF" '
        f'android:strokeWidth="2" android:strokeLineCap="round" '
        f'android:strokeLineJoin="round" android:fillColor="#00000000"/>'
        for p in paths)
    xml = f'''<?xml version="1.0" encoding="utf-8"?>
<!-- Tabler Icons (MIT license) -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp" android:height="24dp"
    android:viewportWidth="24" android:viewportHeight="24">
{body}
</vector>
'''
    open(f"res/drawable/{name}.xml", "w").write(xml)
    print(name)
