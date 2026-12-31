#pragma once

// Match the selected item's wire ID against the game's current enum before spending it.
// An absent alias (the optional lookup returns -1) affects only that berry.
template<class Lookup>
bool catch_berry_has_id(int item, Lookup lookup) {
    switch (item) {
        case 701: return lookup("RazzBerry") == item;
        case 703: return lookup("NanabBerry") == item;
        case 705: return lookup("PinapBerry") == item;
        case 706: return lookup("GoldenRazzBerry") == item;
        case 707: return lookup("GoldenNanabBerry") == item;
        case 708: return lookup("SilverPinapBerry") == item || lookup("GoldenPinapBerry") == item;
        default: return false;
    }
}
