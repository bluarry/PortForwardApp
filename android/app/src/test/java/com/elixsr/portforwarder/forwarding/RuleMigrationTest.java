package com.elixsr.portforwarder.forwarding;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.database.sqlite.SQLiteDatabase;

import com.elixsr.portforwarder.dao.RuleDao;
import com.elixsr.portforwarder.db.RuleDbHelper;
import com.elixsr.portforwarder.models.RuleModel;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.SQLiteMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
public class RuleMigrationTest {
    @Test
    public void upgradesVersionThreeAndStoresExplicitListener() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        try (SQLiteDatabase old = app.openOrCreateDatabase(RuleDbHelper.DATABASE_NAME, 0, null)) {
            old.execSQL("CREATE TABLE rule (rule_id INTEGER PRIMARY KEY, name TEXT,"
                    + " is_tcp INTEGER, is_udp INTEGER, from_interface_name TEXT, from_port INTEGER,"
                    + " target_ip_address TEXT, target_port INTEGER, is_enabled INTEGER)");
            old.execSQL("INSERT INTO rule VALUES(7, '旧规则', 1, 1, 'wlan0', 8080, '127.0.0.1', 80, 1)");
            old.setVersion(3);
        }
        try (RuleDbHelper upgraded = new RuleDbHelper(app)) {
            RuleDao dao = new RuleDao(upgraded);
            RuleModel rule = dao.getAllRuleModels().get(0);
            assertEquals(7L, rule.getId());
            assertEquals("wlan0", rule.getFromInterfaceName());
            assertNull(rule.getListenIp());
            assertTrue(rule.isEnabled());

            rule.setListenIp("127.0.0.1");
            dao.updateRule(rule);
            RuleModel saved = dao.getAllRuleModels().get(0);
            assertEquals("127.0.0.1", saved.getListenIp());
            assertEquals("127.0.0.1", saved.resolveListener().getAddress().getHostAddress());
            assertEquals(8080, saved.resolveListener().getPort());
        }
    }
}
