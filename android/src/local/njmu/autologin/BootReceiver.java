package local.njmu.autologin;
import android.content.*;
public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c,Intent i){
        boolean captive = WifiArrival.PORTAL_ACTION.equals(i.getAction());
        if (captive || WifiArrival.ACTION.equals(i.getAction())) {
            WifiArrival.arrived(c, i.getParcelableExtra(android.net.ConnectivityManager.EXTRA_NETWORK), captive);
            return;
        }
        CampusWifi.sync(c, true);
        if(!AuthScheduler.isEnabled(c))return;
        if(AuthScheduler.isQuietMode(c)){
            AuthScheduler.trigger(c);
        }else{
            AuthScheduler.schedule(c);
            try{c.startForegroundService(new Intent(c,AuthService.class));}
            catch(Exception ex){c.getSharedPreferences("auth",0).edit().putString("serviceStartError",ex.getClass().getSimpleName()).apply();}
        }
    }
}
