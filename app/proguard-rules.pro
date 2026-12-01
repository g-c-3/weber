# Release shrinking (DECISIONS.md 206). Unused code and resources are removed and the rest is optimised; names are kept so
# a crash log saved from the phone is readable without a mapping file. The app uses no reflection; androidx.webkit brings
# its own keep rules.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable
-keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; }
