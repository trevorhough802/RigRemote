# Rig Remote: shrinker rules for the release build.
# Room, DataStore, Compose and coroutines ship their own rules; these cover what is ours.

# Crash reports should still name the file and line.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
