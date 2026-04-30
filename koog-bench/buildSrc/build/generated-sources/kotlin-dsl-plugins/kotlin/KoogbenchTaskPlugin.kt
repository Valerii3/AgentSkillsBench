/**
 * Precompiled [koogbench-task.gradle.kts][Koogbench_task_gradle] script plugin.
 *
 * @see Koogbench_task_gradle
 */
public
class KoogbenchTaskPlugin : org.gradle.api.Plugin<org.gradle.api.Project> {
    override fun apply(target: org.gradle.api.Project) {
        try {
            Class
                .forName("Koogbench_task_gradle")
                .getDeclaredConstructor(org.gradle.api.Project::class.java, org.gradle.api.Project::class.java)
                .newInstance(target, target)
        } catch (e: java.lang.reflect.InvocationTargetException) {
            throw e.targetException
        }
    }
}
