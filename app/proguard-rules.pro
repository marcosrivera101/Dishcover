# Names stay readable: crash reports point at real classes, and nothing that looks a class up
# by name can break. Shrinking and optimizing still run.
-dontobfuscate

# Firestore maps documents onto these classes by reflection, including generic list fields.
-keep class app.godishcover.data.** { *; }
-keepattributes Signature,*Annotation*,InnerClasses,EnclosingMethod

# Sign in with Google through Credential Manager.
-if class androidx.credentials.CredentialManager
-keep class androidx.credentials.playservices.** { *; }
