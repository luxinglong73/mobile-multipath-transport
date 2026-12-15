package com.neu.entities.components;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;

import com.neu.acceleration.R;
import com.neu.entities.node.ProxyServer;

import java.util.ArrayList;
import java.util.List;

public class ServerAdapter extends BaseAdapter {
    private List<String> servers;
    private LayoutInflater minflater;

    public ServerAdapter(LayoutInflater inflater) {
        servers = new ArrayList(ProxyServer.serverMap.keySet());
        this.minflater = inflater;
    }

    @Override
    public int getCount() {
        return ProxyServer.serverMap.size();
    }

    @Override
    public Object getItem(int i) {
        return servers.get(i);
    }

    @Override
    public long getItemId(int i) {
        return 0;
    }

    @Override
    public View getView(int i, View view, ViewGroup viewGroup) {
        View viewServer = minflater.inflate(R.layout.server_label,null);
        TextView label = (TextView) viewServer.findViewById(R.id.textView);
        label.setText(servers.get(i));

        return viewServer;
    }
}
