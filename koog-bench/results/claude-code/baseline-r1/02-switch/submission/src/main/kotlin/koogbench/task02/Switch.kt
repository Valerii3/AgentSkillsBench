package koogbench.task02

class Switch {
    private var state: Boolean = false

    fun switch(on: Boolean) {
        this.state = on
    }

    fun isOn(): Boolean {
        return state
    }
}
