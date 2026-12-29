#import <ApplicationServices/ApplicationServices.h>
#import <Foundation/Foundation.h>
#import <Security/Security.h>
#import <UserNotifications/UserNotifications.h>
#import <dispatch/dispatch.h>
#include <stdio.h>

// The agent can be in the foreground when it receives a code. The center
// holds its delegate weakly, so keep it alive for the process lifetime.
@interface NotiqNotifications : NSObject <UNUserNotificationCenterDelegate>
@end

@implementation NotiqNotifications
- (void)userNotificationCenter:(UNUserNotificationCenter *)center
       willPresentNotification:(UNNotification *)notification
         withCompletionHandler:(void (^)(UNNotificationPresentationOptions))complete {
    if (@available(macOS 11.0, *)) {
        complete(UNNotificationPresentationOptionBanner | UNNotificationPresentationOptionList);
    } else {
        complete(UNNotificationPresentationOptionAlert);
    }
}
@end

static UNUserNotificationCenter *center(void) {
    // An unbundled development binary has no notification identity.
    if (![NSBundle.mainBundle.bundleIdentifier isEqualToString:@"com.hisbaan.notiq"]) return nil;
    static NotiqNotifications *delegate;
    static dispatch_once_t once;
    dispatch_once(&once, ^{
        delegate = [NotiqNotifications new];
        UNUserNotificationCenter.currentNotificationCenter.delegate = delegate;
    });
    return UNUserNotificationCenter.currentNotificationCenter;
}

static void authorize(UNUserNotificationCenter *notifications, void (^completion)(BOOL)) {
    [notifications requestAuthorizationWithOptions:UNAuthorizationOptionAlert
                                completionHandler:^(BOOL granted, NSError *error) {
        if (error) fprintf(stderr, "Notiq: notification authorization failed (%ld)\n", (long)error.code);
        else if (!granted) fprintf(stderr, "Notiq: enable alerts in System Settings > Notifications > Notiq\n");
        if (completion) completion(granted && !error);
    }];
}

static NSString *version(void) {
    return NSBundle.mainBundle.infoDictionary[@"NotiqVersion"] ?: @"development";
}

void notiq_print_version(void) {
    @autoreleasepool {
        printf("Notiq %s\n", version().UTF8String);
    }
}

static NSDictionary *signingInfo(void) {
    SecCodeRef code = NULL;
    if (SecCodeCopySelf(kSecCSDefaultFlags, &code) != errSecSuccess) return nil;
    CFDictionaryRef info = NULL;
    OSStatus status = SecCodeCopySigningInformation(code, kSecCSSigningInformation, &info);
    CFRelease(code);
    return status == errSecSuccess ? CFBridgingRelease(info) : nil;
}

void notiq_print_identity(void) {
    @autoreleasepool {
        NSDictionary *info = signingInfo();
        NSArray *certificates = info[(__bridge NSString *)kSecCodeInfoCertificates];
        NSString *signer = nil;
        if (certificates.count) {
            SecCertificateRef leaf = (__bridge SecCertificateRef)certificates.firstObject;
            signer = CFBridgingRelease(SecCertificateCopySubjectSummary(leaf));
        } else if ([info[(__bridge NSString *)kSecCodeInfoFlags] unsignedIntValue] & kSecCodeSignatureAdhoc) {
            signer = @"ad hoc";
        }
        printf("Version        %s\n", version().UTF8String);
        printf("Signing        %s\n", (signer ?: @"unavailable").UTF8String);
        NSData *hash = info[(__bridge NSString *)kSecCodeInfoUnique];
        if (hash.length) {
            const unsigned char *bytes = hash.bytes;
            printf("CDHash         ");
            for (NSUInteger i = 0; i < hash.length; i++) printf("%02x", bytes[i]);
            printf("\n");
        }
        fflush(stdout);
    }
}

void notiq_request_accessibility(void) {
    @autoreleasepool {
        if (AXIsProcessTrusted()) return;
        NSDictionary *options = @{(__bridge NSString *)kAXTrustedCheckOptionPrompt: @YES};
        // The prompt is asynchronous. The daemon checks trust again before each fill.
        AXIsProcessTrustedWithOptions((__bridge CFDictionaryRef)options);
    }
}

void notiq_notifications_start(void) {
    @autoreleasepool {
        UNUserNotificationCenter *notifications = center();
        if (notifications) authorize(notifications, nil);
        else fprintf(stderr, "Notiq: run the daemon from Notiq.app to enable notifications\n");
    }
}

// Only the short-lived doctor and demo commands wait for a result. Service
// the main run loop while waiting, including during the permission prompt.
static int waitForResult(NSTimeInterval seconds, void (^start)(void (^)(int))) {
    __block int result = -1;
    start(^(int status) {
        dispatch_async(dispatch_get_main_queue(), ^{ result = status; });
    });
    NSTimeInterval deadline = NSProcessInfo.processInfo.systemUptime + seconds;
    while (result < 0 && NSProcessInfo.processInfo.systemUptime < deadline) {
        @autoreleasepool {
            [NSRunLoop.mainRunLoop runUntilDate:[NSDate dateWithTimeIntervalSinceNow:0.05]];
        }
    }
    return result;
}

int notiq_notifications_status(void) {
    @autoreleasepool {
        UNUserNotificationCenter *notifications = center();
        if (!notifications) return 0;
        return waitForResult(3, ^(void (^done)(int)) {
            [notifications getNotificationSettingsWithCompletionHandler:^(UNNotificationSettings *settings) {
                if (settings.authorizationStatus == UNAuthorizationStatusNotDetermined) done(1);
                else if (settings.authorizationStatus == UNAuthorizationStatusDenied) done(2);
                else if (settings.alertSetting != UNNotificationSettingEnabled ||
                         settings.alertStyle == UNAlertStyleNone) done(3);
                else done(4);
            }];
        });
    }
}

static void submit(UNUserNotificationCenter *notifications, BOOL demo, void (^done)(int)) {
    UNMutableNotificationContent *content = [UNMutableNotificationContent new];
    content.title = @"Notiq";
    content.body = demo ? @"Test verification code available" : @"Verification code available";
    UNNotificationRequest *request = [UNNotificationRequest
        requestWithIdentifier:demo ? @"notiq.demo" : @"notiq.code" content:content trigger:nil];
    [notifications addNotificationRequest:request withCompletionHandler:^(NSError *error) {
        if (error) fprintf(stderr, "Notiq: notification request failed (%ld)\n", (long)error.code);
        if (done) done(error == nil);
    }];
}

int notiq_notifications_send(uint8_t demo) {
    @autoreleasepool {
        UNUserNotificationCenter *notifications = center();
        if (!notifications) return 0;
        if (!demo) {
            submit(notifications, NO, nil);
            return 1;
        }
        return waitForResult(60, ^(void (^done)(int)) {
            authorize(notifications, ^(BOOL granted) {
                if (granted) submit(notifications, YES, done);
                else done(0);
            });
        }) == 1;
    }
}
