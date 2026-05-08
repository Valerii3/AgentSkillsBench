package koogbench.task02

class Switch {
    private var isOnState: Boolean = false

    fun switch(on: Boolean) {
        isOnState = on
    }

    fun isOn(): Boolean {
        return isOnState
    }
}
