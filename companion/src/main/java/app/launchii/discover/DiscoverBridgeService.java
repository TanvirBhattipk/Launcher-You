package app.launchii.discover;

import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.os.Process;
import android.os.RemoteException;
import android.util.Log;
import android.view.WindowManager;

/**
 * Debuggable companion bridge between Launchii (release-signed) and the Google app's
 * Discover minus-one overlay ({@code com.android.launcher3.WINDOW_OVERLAY}).
 *
 * <p>The Google app accepts third-party {@code WINDOW_OVERLAY} clients only when the caller is
 * debuggable or a privileged system launcher. This tiny pure-Java companion binds to the Google
 * app on Launchii's behalf and relays {@code ILauncherOverlay} transactions (replaying the latest
 * {@code windowAttached2} and {@code setActivityState} once Google connects or reconnects).
 */
public final class DiscoverBridgeService extends Service {

    private static final String TAG = "LaunchiiDiscover";
    private static final String GOOGLE_PKG = "com.google.android.googlequicksearchbox";
    private static final String ACTION_OVERLAY = "com.android.launcher3.WINDOW_OVERLAY";
    private static final String DESCRIPTOR = "com.google.android.libraries.launcherclient.ILauncherOverlay";
    private static final String CALLBACK_DESCRIPTOR = "com.google.android.libraries.launcherclient.ILauncherOverlayCallback";

    private static final int TX_START_SCROLL = 1;
    private static final int TX_ON_SCROLL = 2;
    private static final int TX_END_SCROLL = 3;
    private static final int TX_WINDOW_ATTACHED = 4;
    private static final int TX_WINDOW_DETACHED = 5;
    private static final int TX_CLOSE_OVERLAY = 6;
    private static final int TX_ON_PAUSE = 7;
    private static final int TX_ON_RESUME = 8;
    private static final int TX_OPEN_OVERLAY = 9;
    private static final int TX_WINDOW_ATTACHED_2 = 14;
    private static final int TX_SET_ACTIVITY_STATE = 16;
    private static final int TX_OPEN_OVERLAY_BUNDLE = 18;
    private static final int TX_CLOSE_OVERLAY_BUNDLE = 19;

    private static final int CB_STATUS_CHANGED = 2;

    private BridgeSession activeSession;

    @Override
    public IBinder onBind(Intent intent) {
        if (activeSession != null) activeSession.destroy();
        Uri data = intent != null ? intent.getData() : null;
        String v = data != null && data.getQueryParameter("v") != null ? data.getQueryParameter("v") : "10";
        String cv = data != null && data.getQueryParameter("cv") != null ? data.getQueryParameter("cv") : "19";
        BridgeSession session = new BridgeSession(v, cv);
        activeSession = session;
        session.connect();
        return session;
    }

    @Override
    public boolean onUnbind(Intent intent) {
        if (activeSession != null) {
            activeSession.destroy();
            activeSession = null;
        }
        return false;
    }

    @Override
    public void onDestroy() {
        if (activeSession != null) {
            activeSession.destroy();
            activeSession = null;
        }
        super.onDestroy();
    }

    private final class BridgeSession extends Binder implements ServiceConnection {
        private final String apiVersion;
        private final String clientVersion;
        private final Object lock = new Object();

        private IBinder googleBinder;
        private boolean bound;
        private boolean destroyed;

        private Bundle attachBundle;
        private WindowManager.LayoutParams attachLayoutParams;
        private int attachOptions = 7;
        private IBinder callbackBinder;
        private Integer activityState;

        BridgeSession(String apiVersion, String clientVersion) {
            this.apiVersion = apiVersion;
            this.clientVersion = clientVersion;
        }

        void connect() {
            Uri uri = Uri.parse("app://" + getPackageName() + ":" + Process.myUid())
                .buildUpon()
                .appendQueryParameter("v", apiVersion)
                .appendQueryParameter("cv", clientVersion)
                .build();
            Intent intent = new Intent(ACTION_OVERLAY)
                .setPackage(GOOGLE_PKG)
                .setData(uri);
            try {
                bound = bindService(intent, this, Context.BIND_AUTO_CREATE | Context.BIND_IMPORTANT);
                Log.i(TAG, "bind Google overlay bound=" + bound + " v=" + apiVersion + " cv=" + clientVersion);
            } catch (Exception e) {
                Log.w(TAG, "bind Google overlay failed", e);
            }
        }

        void destroy() {
            final boolean shouldUnbind;
            synchronized (lock) {
                if (destroyed) return;
                destroyed = true;
                shouldUnbind = bound;
                bound = false;
                googleBinder = null;
                attachBundle = null;
                attachLayoutParams = null;
                callbackBinder = null;
            }
            if (shouldUnbind) {
                try {
                    unbindService(this);
                } catch (Exception ignored) {
                }
            }
        }

        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            final Bundle bundle;
            final WindowManager.LayoutParams lp;
            final int opts;
            final IBinder cb;
            final Integer state;
            synchronized (lock) {
                if (destroyed) return;
                googleBinder = service;
                bundle = attachBundle;
                lp = attachLayoutParams;
                opts = attachOptions;
                cb = callbackBinder;
                state = activityState;
            }
            Log.i(TAG, "Google overlay connected; replay=" + (bundle != null || lp != null));
            if (service == null) return;
            if (bundle != null && cb != null) {
                sendWindowAttached2(service, bundle, cb);
                if (state != null) sendInt(service, TX_SET_ACTIVITY_STATE, state);
            } else if (lp != null && cb != null) {
                sendWindowAttached(service, lp, cb, opts);
                if (state != null) sendInt(service, TX_SET_ACTIVITY_STATE, state);
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            final IBinder cb;
            synchronized (lock) {
                googleBinder = null;
                cb = callbackBinder;
            }
            Log.i(TAG, "Google overlay disconnected");
            if (cb != null) notifyStatus(cb, 0);
        }

        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            if (code > FIRST_CALL_TRANSACTION + 0x00ffffff) {
                return super.onTransact(code, data, reply, flags);
            }
            data.enforceInterface(DESCRIPTOR);
            final IBinder remote;
            synchronized (lock) {
                remote = googleBinder;
            }
            switch (code) {
                case TX_START_SCROLL:
                    if (remote != null) sendEmpty(remote, TX_START_SCROLL);
                    return true;
                case TX_ON_SCROLL: {
                    float progress = data.readFloat();
                    if (remote != null) sendFloat(remote, TX_ON_SCROLL, progress);
                    return true;
                }
                case TX_END_SCROLL:
                    if (remote != null) sendEmpty(remote, TX_END_SCROLL);
                    return true;
                case TX_WINDOW_ATTACHED: {
                    WindowManager.LayoutParams lp = data.readInt() != 0
                        ? WindowManager.LayoutParams.CREATOR.createFromParcel(data) : null;
                    IBinder cb = data.readStrongBinder();
                    int opts = data.readInt();
                    synchronized (lock) {
                        attachBundle = null;
                        attachLayoutParams = lp;
                        attachOptions = opts;
                        callbackBinder = cb;
                    }
                    if (remote != null && lp != null && cb != null) {
                        sendWindowAttached(remote, lp, cb, opts);
                    }
                    return true;
                }
                case TX_WINDOW_DETACHED: {
                    int changing = data.readInt();
                    synchronized (lock) {
                        attachBundle = null;
                        attachLayoutParams = null;
                    }
                    if (remote != null) sendInt(remote, TX_WINDOW_DETACHED, changing);
                    return true;
                }
                case TX_CLOSE_OVERLAY: {
                    int closeFlags = data.readInt();
                    if (remote != null) sendInt(remote, TX_CLOSE_OVERLAY, closeFlags);
                    return true;
                }
                case TX_ON_PAUSE:
                    synchronized (lock) { activityState = 1; }
                    if (remote != null) sendEmpty(remote, TX_ON_PAUSE);
                    return true;
                case TX_ON_RESUME:
                    synchronized (lock) { activityState = 3; }
                    if (remote != null) sendEmpty(remote, TX_ON_RESUME);
                    return true;
                case TX_OPEN_OVERLAY: {
                    int openFlags = data.readInt();
                    if (remote != null) sendInt(remote, TX_OPEN_OVERLAY, openFlags);
                    return true;
                }
                case TX_WINDOW_ATTACHED_2: {
                    Bundle bundle = data.readInt() != 0 ? Bundle.CREATOR.createFromParcel(data) : null;
                    IBinder cb = data.readStrongBinder();
                    synchronized (lock) {
                        attachBundle = bundle;
                        attachLayoutParams = null;
                        callbackBinder = cb;
                    }
                    if (remote != null && bundle != null && cb != null) {
                        sendWindowAttached2(remote, bundle, cb);
                    }
                    return true;
                }
                case TX_SET_ACTIVITY_STATE: {
                    int state = data.readInt();
                    synchronized (lock) { activityState = state; }
                    if (remote != null) sendInt(remote, TX_SET_ACTIVITY_STATE, state);
                    return true;
                }
                case TX_OPEN_OVERLAY_BUNDLE: {
                    Bundle bundle = data.readInt() != 0 ? Bundle.CREATOR.createFromParcel(data) : null;
                    if (remote != null && bundle != null) sendBundle(remote, TX_OPEN_OVERLAY_BUNDLE, bundle);
                    return true;
                }
                case TX_CLOSE_OVERLAY_BUNDLE: {
                    Bundle bundle = data.readInt() != 0 ? Bundle.CREATOR.createFromParcel(data) : null;
                    if (remote != null && bundle != null) sendBundle(remote, TX_CLOSE_OVERLAY_BUNDLE, bundle);
                    return true;
                }
                default:
                    return super.onTransact(code, data, reply, flags);
            }
        }

        private void sendEmpty(IBinder remote, int code) {
            Parcel p = Parcel.obtain();
            try {
                p.writeInterfaceToken(DESCRIPTOR);
                remote.transact(code, p, null, IBinder.FLAG_ONEWAY);
            } catch (RemoteException e) {
                Log.w(TAG, "forward tx=" + code + " failed: " + e.getMessage());
            } finally {
                p.recycle();
            }
        }

        private void sendInt(IBinder remote, int code, int v) {
            Parcel p = Parcel.obtain();
            try {
                p.writeInterfaceToken(DESCRIPTOR);
                p.writeInt(v);
                remote.transact(code, p, null, IBinder.FLAG_ONEWAY);
            } catch (RemoteException e) {
                Log.w(TAG, "forward tx=" + code + " failed: " + e.getMessage());
            } finally {
                p.recycle();
            }
        }

        private void sendFloat(IBinder remote, int code, float v) {
            Parcel p = Parcel.obtain();
            try {
                p.writeInterfaceToken(DESCRIPTOR);
                p.writeFloat(v);
                remote.transact(code, p, null, IBinder.FLAG_ONEWAY);
            } catch (RemoteException e) {
                Log.w(TAG, "forward tx=" + code + " failed: " + e.getMessage());
            } finally {
                p.recycle();
            }
        }

        private void sendBundle(IBinder remote, int code, Bundle b) {
            Parcel p = Parcel.obtain();
            try {
                p.writeInterfaceToken(DESCRIPTOR);
                p.writeInt(1);
                b.writeToParcel(p, 0);
                remote.transact(code, p, null, IBinder.FLAG_ONEWAY);
            } catch (RemoteException e) {
                Log.w(TAG, "forward tx=" + code + " failed: " + e.getMessage());
            } finally {
                p.recycle();
            }
        }

        private void sendWindowAttached(IBinder remote, WindowManager.LayoutParams lp, IBinder cb, int opts) {
            Parcel p = Parcel.obtain();
            try {
                p.writeInterfaceToken(DESCRIPTOR);
                p.writeInt(1);
                lp.writeToParcel(p, 0);
                p.writeStrongBinder(cb);
                p.writeInt(opts);
                remote.transact(TX_WINDOW_ATTACHED, p, null, IBinder.FLAG_ONEWAY);
            } catch (RemoteException e) {
                Log.w(TAG, "forward windowAttached failed: " + e.getMessage());
            } finally {
                p.recycle();
            }
        }

        private void sendWindowAttached2(IBinder remote, Bundle bundle, IBinder cb) {
            Parcel p = Parcel.obtain();
            try {
                p.writeInterfaceToken(DESCRIPTOR);
                p.writeInt(1);
                bundle.writeToParcel(p, 0);
                p.writeStrongBinder(cb);
                remote.transact(TX_WINDOW_ATTACHED_2, p, null, IBinder.FLAG_ONEWAY);
            } catch (RemoteException e) {
                Log.w(TAG, "forward windowAttached2 failed: " + e.getMessage());
            } finally {
                p.recycle();
            }
        }

        private void notifyStatus(IBinder cb, int status) {
            Parcel p = Parcel.obtain();
            try {
                p.writeInterfaceToken(CALLBACK_DESCRIPTOR);
                p.writeInt(status);
                cb.transact(CB_STATUS_CHANGED, p, null, IBinder.FLAG_ONEWAY);
            } catch (RemoteException ignored) {
            } finally {
                p.recycle();
            }
        }
    }
}
