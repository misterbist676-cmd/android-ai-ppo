# Add project specific ProGuard rules here.
# By default, the flags in this file are appended to rules specified
# in /Users/.../build-tools/**/proguard-android.txt
# You can change the include path and order by changing the proguardFiles
# directive in build.gradle.kts.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# Keep AccessibilityService
-keep class com.example.android_aippo.TouchControllerService {
    *;
}

# Keep ScreenCaptureService
-keep class com.example.android_aippo.ScreenCaptureService {
    *;
}

# Keep OverlayService
-keep class com.example.android_aippo.OverlayService {
    *;
}
