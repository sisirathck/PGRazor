"""The logo can only claim progress after consecutive healthy Unity samples."""
import subprocess
import tempfile
import unittest
from pathlib import Path

from test_control_java import java_tools


class AodPulseTest(unittest.TestCase):
    def test_pulse_freshness(self):
        compiler, java = java_tools()
        source = Path(__file__).resolve().parents[1] / 'src/dev/pgrazor/AodPulse.java'
        with tempfile.TemporaryDirectory() as directory:
            fixture = Path(directory) / 'PulseTest.java'
            fixture.write_text("""package dev.pgrazor;
public class PulseTest {
    public static void main(String[] args) {
        AodPulse pulse = new AodPulse();
        long[] state = {1, 0, 0, 10, 1, 99, 1};
        pulse.reset(1000);
        assert !pulse.update(1000, state);
        assert !pulse.update(1500, state);
        state[3]++;
        assert pulse.update(2000, state);
        assert pulse.update(3999, state);
        assert !pulse.update(4000, state);
        state[4]++;
        state[3]++;
        assert !pulse.update(4500, state);
        state[3]++;
        assert pulse.update(5000, state);
        state[2] = 1;
        assert !pulse.update(5500, state);
        state[2] = 0;
        assert !pulse.update(6000, state);
        assert !pulse.update(6500, null);
        assert !pulse.update(7000, new long[6]);
        pulse.reset(7500);
        assert !pulse.update(8000, state);
        state[3]++;
        assert pulse.update(8500, state);
        state[1] = 1;
        assert !pulse.update(9000, state);
    }
}""", encoding='utf-8')
            subprocess.run([compiler, '-d', directory, source, fixture], check=True)
            subprocess.run([java, '-ea', '-cp', directory, 'dev.pgrazor.PulseTest'], check=True)
