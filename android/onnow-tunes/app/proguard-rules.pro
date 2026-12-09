# attacker can no longer locate the security code by grepping for
# "IntegrityGuard" or "signingCertMatches" in the obfuscated DEX.
#-keep class tv.vesper.app.security.IntegrityGuard { *; }

# v2.11.8 — NewPipeExtractor ProGuard rules (from the official
# NewPipeExtractor README).  Mozilla Rhino is used at runtime to
# execute YouTube's obfuscated signature-decoding JavaScript;
# stripping its classes breaks stream URL extraction.
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.tools.**

# Keep NewPipeExtractor entry points reachable from our Kotlin code.
-keep class org.schabi.newpipe.extractor.** { *; }
-dontwarn org.schabi.newpipe.extractor.**

# Rhino (bundled by NewPipeExtractor) references desktop-JVM APIs
# (java.beans, javax.script, jdk.dynalink) that don't exist on
# Android.  They're only touched by Rhino's optional scripting
# front-ends we never use, so silence R8's missing-class errors.
-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn jdk.dynalink.**

-dontwarn org.jsoup.**
-dontwarn com.google.re2j.**
-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn jdk.dynalink.**
-keep class androidx.media3.session.** { *; }
