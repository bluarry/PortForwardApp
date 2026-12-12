/*
 * Fwd: the port forwarding app
 * Copyright (C) 2016  Elixsr Ltd
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.elixsr.portforwarder.models;

import android.util.Log;

import java.io.Serializable;
import java.net.InetSocketAddress;
import com.elixsr.portforwarder.util.RuleHelper;
import android.net.InetAddresses;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.Enumeration;

/**
 * The {@link RuleModel} class represents a Forwarding Rule.
 *
 * @author Niall McShane
 */
public class RuleModel implements Serializable {

    private static final String TAG = "RuleModel";

    private long id;

    private boolean isTcp;

    private boolean isUdp;

    private String name;

    private String fromInterfaceName;
    private String listenIp;

    private int fromPort;

    private InetSocketAddress target;

    private boolean isEnabled = true;

    // Null constructor - for object building
    public RuleModel() {

    }

    public RuleModel(boolean isTcp, boolean isUdp, String name, String fromInterfaceName, int fromPort, InetSocketAddress target) {
        this.isTcp = isTcp;
        this.isUdp = isUdp;
        this.name = name;
        this.fromInterfaceName = fromInterfaceName;
        this.fromPort = fromPort;
        this.target = target;
    }

    public RuleModel(boolean isTcp, boolean isUdp, String name, String fromInterfaceName, int fromPort, String targetIp, int targetPort) {
        this(isTcp, isUdp, name, fromInterfaceName, fromPort, new InetSocketAddress(targetIp, targetPort));
    }

    public long getId() {
        return id;
    }

    public void setId(long id) {
        this.id = id;
    }

    public boolean isTcp() {
        return isTcp;
    }

    public void setIsTcp(boolean isTcp) {
        this.isTcp = isTcp;
    }

    public boolean isUdp() {
        return isUdp;
    }

    public void setIsUdp(boolean isUdp) {
        this.isUdp = isUdp;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getFromInterfaceName() {
        return fromInterfaceName;
    }

    public void setFromInterfaceName(String fromInterfaceName) {
        this.fromInterfaceName = fromInterfaceName;
    }

    public int getFromPort() {
        return fromPort;
    }

    public void setFromPort(int fromPort) {
        this.fromPort = fromPort;
    }

    public InetSocketAddress getTarget() {
        return target;
    }

    public void setTarget(InetSocketAddress target) {
        this.target = target;
    }

    public String getListenIp() {
        return listenIp;
    }

    public void setListenIp(String listenIp) {
        this.listenIp = listenIp;
    }

    public InetSocketAddress resolveListener() throws SocketException {
        if (listenIp != null && !listenIp.isEmpty()) {
            return new InetSocketAddress(InetAddresses.parseNumericAddress(listenIp), fromPort);
        }
        // Preserve bindings from versions that stored an interface name instead of a listen IP.
        Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
        while (fromInterfaceName != null && interfaces != null && interfaces.hasMoreElements()) {
            NetworkInterface network = interfaces.nextElement();
            if (!fromInterfaceName.equals(network.getDisplayName())) {
                continue;
            }
            for (InetAddress address : java.util.Collections.list(network.getInetAddresses())) {
                if (address instanceof Inet4Address) {
                    return new InetSocketAddress(address, fromPort);
                }
            }
        }
        throw new IllegalArgumentException("No address for the saved listener");
    }

    /**
     * Return the target port as an integer
     *
     * @return the target port integer.
     */
    public int getTargetPort() {
        return this.target.getPort();
    }

    /**
     * Validate all data held within the model.
     * <p/>
     * Validation rules: <ul> <li>Name should not be null & greater than 0 characters</li>
     * <li>Either TCP or UDP should be true</li> <li>From Interface should not be null & greater
     * than 0 characters</li> <li>From port should be greater than minimum port and smaller than
     * max</li> <li>Target port should be greater than minimum port and smaller than max </li
     * <li>Target IP address should not be null & greater than 0 characters</li> </ul>
     *
     * @return true if valid, false if not valid.
     */
    public boolean isValid() {

        // Ensure the rule has a name
        if (name == null || name.length() <= 0) {
            return false;
        }

        // It must either be one or the other, or even both
        if (!isTcp && !isUdp) {
            return false;
        }

        if ((listenIp == null || listenIp.isEmpty()) && (fromInterfaceName == null || fromInterfaceName.isEmpty())) {
            return false;
        }

        if (fromPort < RuleHelper.MIN_PORT_VALUE || fromPort > RuleHelper.MAX_PORT_VALUE) {
            return false;
        }

        try {
            // Ensure that the value is greater than the minimum, and smaller than max
            if (getTargetPort() <= 0 || getTargetPort() < RuleHelper.TARGET_MIN_PORT || getTargetPort() > RuleHelper.MAX_PORT_VALUE) {
                return false;
            }
        } catch (NullPointerException e) {
            Log.e(TAG, "Target object was null.", e);
            return false;
        }


        // The new rule activity should take care of IP address validation
        if (target.getAddress() == null) {
            return false;
        }

        return true;

    }

    public boolean isEnabled() {
        return isEnabled;
    }

    public void setEnabled(boolean enabled) {
        isEnabled = enabled;
    }
}
