# The month and rates widgets look their views up by name (res() in ExtraWidgets.kt).
-keep class app.ratecal.R$id { public static <fields>; }

# WorkManager stores this class name; downloads scheduled by an older version must still find it.
-keep class app.ratecal.work.RefreshWorker { <init>(...); }

# Readable line numbers in crash reports, together with mapping.txt from the build.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
