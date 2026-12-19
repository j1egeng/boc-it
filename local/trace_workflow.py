"""Read-only trace for an application in the local review database."""
import argparse
from run import sql

def trace(app_id):
    application = sql(f"""SELECT id, workflow_id, execution_id, status, task, assignee
        FROM bocit_local.bdap_app WHERE id={int(app_id)}""")
    if not application:
        raise SystemExit("No such application.")
    _, model, instance, status, task, role = application.split('\t')
    if not instance.isdigit():
        raise SystemExit("Legacy demo record. No Activiti instance for this ID.")
    print(f"Application {app_id} | {model} | instance {instance} | status {status}")
    tasks = sql(f"""SELECT TASK_DEF_KEY_, ASSIGNEE_, IF(END_TIME_ IS NULL,'active','ended')
        FROM bocit_workflow.ACT_HI_TASKINST WHERE PROC_INST_ID_='{instance}'
        ORDER BY START_TIME_, CAST(ID_ AS UNSIGNED)""")
    comments = sql(f"""SELECT u.login_name,c.action_type
        FROM bocit_local.bdap_comment c JOIN bocit_local.sys_user u ON c.created_by=u.user_id
        WHERE c.app_id={int(app_id)} ORDER BY c.id""")
    print("Engine tasks (role, state)")
    for n,line in enumerate(filter(None,tasks.splitlines()),1):
        print(f"  {n}.",*line.split('\t'))
    actions = ['submit','reject','approve','resubmit','reassign','finish','return']
    print("Application events (actor, action)")
    for n,line in enumerate(filter(None,comments.splitlines()),1):
        actor, action = line.split('\t')
        print(f"  {n}. {actor} {actions[int(action)]}")
    current = sql(f"""SELECT TASK_DEF_KEY_,ASSIGNEE_ FROM bocit_workflow.ACT_RU_TASK
        WHERE PROC_INST_ID_='{instance}'""")
    expected = '' if status in ('c','x') else task+'\t'+role
    if not tasks or current != expected or (not current and status not in ('c','x')):
        raise SystemExit("Mismatch or missing instance. Check the two databases.")
    print("Current task matches the application.")

if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument("app_id",type=int)
    trace(parser.parse_args().app_id)
